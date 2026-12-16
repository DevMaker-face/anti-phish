package main

import (
	"context"
	"crypto/tls"
	"encoding/csv"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"log"
	"math"
	"net"
	"net/http"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"regexp"
	"runtime"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/miekg/dns"
	"github.com/redis/go-redis/v9"
	"gopkg.in/yaml.v3"

	"antiphish-dns/internal/reputation"
)

const (
	Version   = "1.0.0"
	AppName   = "antiphish-dns"
	ConfigDir = "antiphish-dns"
)

type Config struct {
	Server      ServerConfig      `yaml:"server"`
	Redis       RedisConfig       `yaml:"redis"`
	Blocklists  []BlocklistConfig `yaml:"blocklists"`
	Heuristics  HeuristicsConfig  `yaml:"heuristics"`
	Reputation  ReputationConfig  `yaml:"reputation"`
	Whitelist   []string          `yaml:"whitelist"`
	Logging     LoggingConfig     `yaml:"logging"`
	System      SystemConfig      `yaml:"system"`
}

type ServerConfig struct {
	Listen   string   `yaml:"listen"`
	Upstream []string `yaml:"upstream"`
	Timeout  string   `yaml:"timeout"`
}

type RedisConfig struct {
	Addr      string `yaml:"addr"`
	DB        int    `yaml:"db"`
	KeyPrefix string `yaml:"key_prefix"`
	Enabled   bool   `yaml:"enabled"`
}

type BlocklistConfig struct {
	Name    string `yaml:"name"`
	URL     string `yaml:"url"`
	Format  string `yaml:"format"`
	Column  int    `yaml:"column"`
	Refresh string `yaml:"refresh"`
}

type HeuristicsConfig struct {
	Enabled            bool     `yaml:"enabled"`
	MaxSubdomainDepth  int      `yaml:"max_subdomain_depth"`
	SuspiciousTLDs     []string `yaml:"suspicious_tlds"`
	BrandKeywords      []string `yaml:"brand_keywords"`
	PunycodeCheck      bool     `yaml:"punycode_check"`
	EntropyThreshold   float64  `yaml:"entropy_threshold"`
	MinDomainAgeDays   int      `yaml:"min_domain_age_days"`
}

type ReputationConfig struct {
	Enabled            bool     `yaml:"enabled"`
	BlockThreshold     float64  `yaml:"block_threshold"`      // 0-100
	WarnThreshold      float64  `yaml:"warn_threshold"`       // 0-100
	CacheTTLHours      int      `yaml:"cache_ttl_hours"`
	EnableWhois        bool     `yaml:"enable_whois"`
	EnableSSLCheck     bool     `yaml:"enable_ssl_check"`
	EnableDNSAnalysis  bool     `yaml:"enable_dns_analysis"`
	EnableContentCheck bool     `yaml:"enable_content_check"`
	MinDomainAgeDays   int      `yaml:"min_domain_age_days"`
	MaxDomainAgeDays   int      `yaml:"max_domain_age_days"`
}

type LoggingConfig struct {
	Level      string `yaml:"level"`
	Format     string `yaml:"format"`
	BlockedLog bool   `yaml:"blocked_log"`
	AllowedLog bool   `yaml:"allowed_log"`
	File       string `yaml:"file"`
}

type SystemConfig struct {
	AutoConfigureDNS bool   `yaml:"auto_configure_dns"`
	Interface        string `yaml:"interface"`
	BackupDNS        string `yaml:"backup_dns"`
}

type BlocklistEntry struct {
	Domain    string
	Source    string
	ExpiresAt time.Time
}

var (
	cfg           Config
	redisClient   *redis.Client
	blocklistMu   sync.RWMutex
	blocklist     map[string]BlocklistEntry
	whitelistSet  map[string]bool
	upstreamAddrs []string
	client        *http.Client
	timeout       time.Duration
	configPath    string
	isService     bool
	originalDNS   []string
	reputationEngine *reputation.ReputationEngine
)

func main() {
	fmt.Fprintln(os.Stderr, "=== MAIN STARTED ===")
	var (
		showVersion   = flag.Bool("version", false, "Show version")
		showHelp      = flag.Bool("help", false, "Show help")
		configFile    = flag.String("config", "", "Config file path")
		installFlag   = flag.Bool("install", false, "Install as system service")
		uninstallFlag = flag.Bool("uninstall", false, "Uninstall system service")
		statusFlag    = flag.Bool("status", false, "Show service status")
		_ = flag.Bool("test", false, "Test configuration and exit")
		runOnce       = flag.Bool("run-once", false, "Run once (for testing)")
		repTest       = flag.String("rep-test", "", "Test reputation for a domain")
	)
	flag.Parse()

	if *showVersion {
		fmt.Printf("%s version %s\n", AppName, Version)
		os.Exit(0)
	}
	if *showHelp {
		printHelp()
		os.Exit(0)
	}

	loadConfig(*configFile)

	if *installFlag {
		installService()
		os.Exit(0)
	}
	if *uninstallFlag {
		uninstallService()
		os.Exit(0)
	}
	if *statusFlag {
		showStatus()
		os.Exit(0)
	}
	if *repTest != "" {
		testReputation(*repTest)
		os.Exit(0)
	}

	initRedis()
	initWhitelist()
	initHTTPClient()
	initReputationEngine()
	loadBlocklists()
	startBlocklistRefresh()

	if cfg.System.AutoConfigureDNS && !isService {
		if err := configureSystemDNS(true); err != nil {
			log.Printf("Warning: Failed to configure system DNS: %v", err)
		}
		defer configureSystemDNS(false)
	}

	dns.HandleFunc(".", handleDNSRequest)

	server := &dns.Server{
		Addr:         cfg.Server.Listen,
		Net:          "udp",
		ReadTimeout:  timeout,
		WriteTimeout: timeout,
	}

	tcpServer := &dns.Server{
		Addr:         cfg.Server.Listen,
		Net:          "tcp",
		ReadTimeout:  timeout,
		WriteTimeout: timeout,
	}

	log.Printf("Starting %s v%s on %s", AppName, Version, cfg.Server.Listen)
	log.Printf("Upstream DNS: %v", upstreamAddrs)
	log.Printf("Blocklists loaded: %d entries", len(blocklist))
	if cfg.Reputation.Enabled {
		log.Printf("Reputation engine: ENABLED (block threshold: %.0f, warn: %.0f)", cfg.Reputation.BlockThreshold, cfg.Reputation.WarnThreshold)
	}

	go func() {
		if err := server.ListenAndServe(); err != nil {
			log.Printf("Warning: UDP server failed (port 5353 needs admin): %v", err)
		}
	}()

	go func() {
		if err := tcpServer.ListenAndServe(); err != nil {
			log.Printf("Warning: TCP server failed: %v", err)
		}
	}()

	log.Printf("About to start stats HTTP server goroutine...")
	go startStatsServer()
	log.Printf("Stats HTTP server goroutine launched")
	
	log.Printf("Stats HTTP server started on 127.0.0.1:8053")

	log.Printf("Waiting for signals...")
	
	if *runOnce {
		time.Sleep(2 * time.Second)
		log.Println("Test run complete")
		return
	}

	log.Printf("About to wait for signals...")
	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	sig := <-sigCh
	log.Printf("Received signal: %v", sig)
	log.Println("Shutting down...")
	server.Shutdown()
	tcpServer.Shutdown()
	log.Println("Main function returning")
}





// Stats tracking
var (
	statsMu          sync.Mutex
	totalQueries     int64
	blockedDomains   int64
	threatsDetected  int64
)

// startStatsServer starts the HTTP stats server
func startStatsServer() {
	mux := http.NewServeMux()
	mux.HandleFunc("/stats", handleStats)
	mux.HandleFunc("/health", handleHealth)
	
	addr := "127.0.0.1:8053"
	log.Printf("Starting stats HTTP server on %s", addr)
	if err := http.ListenAndServe(addr, mux); err != nil {
		log.Printf("Stats HTTP server failed: %v", err)
	}
}

func handleStats(w http.ResponseWriter, r *http.Request) {
	statsMu.Lock()
	defer statsMu.Unlock()
	
	w.Header().Set("Content-Type", "application/json")
	fmt.Fprintf(w, `{"total_queries":%d,"blocked_domains":%d,"threats_detected":%d}`, totalQueries, blockedDomains, threatsDetected)
}

func handleHealth(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json")
	fmt.Fprintf(w, `{"status":"healthy"}`)
}

// incrementStats increments the appropriate counter
func incrementStats(queryType string) {
	statsMu.Lock()
	defer statsMu.Unlock()
	
	totalQueries++
	switch queryType {
	case "blocked":
		blockedDomains++
	case "threat":
		threatsDetected++
	}
}

func printHelp() {
	fmt.Printf(`%s - Local DNS-based anti-phishing proxy with reputation engine

Usage: %s [options]

Options:
  -version          Show version
  -help             Show this help
  -config string    Config file path (default: auto-detect)
  -install          Install as system service
  -uninstall        Uninstall system service
  -status           Show service status
  -test             Test configuration and exit
  -run-once         Run once for testing
  -rep-test domain  Test reputation analysis for a domain

Configuration:
  The config file is searched in:
    1. -config flag
    2. ./config.yaml
    3. ~/.config/%s/config.yaml
    4. /etc/%s/config.yaml

Features:
  - Blocks phishing domains via threat feeds (PhishTank, URLhaus, OpenPhish, Abuse.ch)
  - Heuristic detection: punycode, brand impersonation, suspicious TLDs, entropy
  - Reputation engine: domain age, SSL, DNS config, content analysis, WHOIS
  - Automatic feed updates every 6 hours
  - Optional system DNS auto-configuration
  - Redis caching (optional)
  - Whitelist support

`, AppName, AppName, ConfigDir, ConfigDir)
}

func loadConfig(configFile string) {
	paths := []string{}
	if configFile != "" {
		paths = append(paths, configFile)
	}
	paths = append(paths,
		"config.yaml",
		filepath.Join(os.Getenv("HOME"), ".config", ConfigDir, "config.yaml"),
		"/etc/"+ConfigDir+"/config.yaml",
	)

	var data []byte
	var err error
	for _, p := range paths {
		data, err = os.ReadFile(p)
		if err == nil {
			configPath = p
			break
		}
	}

	if data == nil {
		cfg = defaultConfig()
		saveDefaultConfig()
		blocklist = make(map[string]BlocklistEntry)
		return
	}

	if err := yaml.Unmarshal(data, &cfg); err != nil {
		log.Fatalf("Failed to parse config: %v", err)
	}

	// Set defaults for missing values
	if cfg.Server.Listen == "" {
		cfg.Server.Listen = "127.0.0.1:5354"
	}
	if len(cfg.Server.Upstream) == 0 {
		cfg.Server.Upstream = []string{"1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"}
	}
	if cfg.Server.Timeout == "" {
		cfg.Server.Timeout = "5s"
	}
	if len(cfg.Heuristics.SuspiciousTLDs) == 0 {
		cfg.Heuristics.SuspiciousTLDs = defaultSuspiciousTLDs()
	}
	if len(cfg.Heuristics.BrandKeywords) == 0 {
		cfg.Heuristics.BrandKeywords = defaultBrandKeywords()
	}
	if cfg.Heuristics.EntropyThreshold == 0 {
		cfg.Heuristics.EntropyThreshold = 3.5
	}
	if cfg.Heuristics.MaxSubdomainDepth == 0 {
		cfg.Heuristics.MaxSubdomainDepth = 5
	}
	if cfg.Reputation.BlockThreshold == 0 {
		cfg.Reputation.BlockThreshold = 70
	}
	if cfg.Reputation.WarnThreshold == 0 {
		cfg.Reputation.WarnThreshold = 40
	}
	if cfg.Reputation.CacheTTLHours == 0 {
		cfg.Reputation.CacheTTLHours = 4
	}
	if cfg.Reputation.MinDomainAgeDays == 0 {
		cfg.Reputation.MinDomainAgeDays = 30
	}
	if cfg.Reputation.MaxDomainAgeDays == 0 {
		cfg.Reputation.MaxDomainAgeDays = 365 * 10
	}

	timeout, _ = time.ParseDuration(cfg.Server.Timeout)
	upstreamAddrs = cfg.Server.Upstream
	blocklist = make(map[string]BlocklistEntry)
}

func defaultConfig() Config {
	return Config{
		Server: ServerConfig{
			Listen:   "127.0.0.1:5354",
			Upstream: []string{"1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"},
			Timeout:  "5s",
		},
		Redis: RedisConfig{
			Addr:      "localhost:6379",
			DB:        0,
			KeyPrefix: "antiphish:",
			Enabled:   false,
		},
		Blocklists: []BlocklistConfig{
			{Name: "phishtank", URL: "https://data.phishtank.com/data/online-valid.csv", Format: "csv", Column: 1, Refresh: "6h"},
			{Name: "openphish", URL: "https://openphish.com/feed.txt", Format: "txt", Refresh: "6h"},
			{Name: "urlhaus", URL: "https://urlhaus.abuse.ch/downloads/csv_online/", Format: "csv", Column: 2, Refresh: "1h"},
			{Name: "abuse_ch", URL: "https://feodotracker.abuse.ch/downloads/ipblocklist.csv", Format: "csv", Column: 0, Refresh: "1h"},
		},
		Heuristics: HeuristicsConfig{
			Enabled:            true,
			MaxSubdomainDepth:  5,
			SuspiciousTLDs:     defaultSuspiciousTLDs(),
			BrandKeywords:      defaultBrandKeywords(),
			PunycodeCheck:      true,
			EntropyThreshold:   3.5,
			MinDomainAgeDays:   30,
		},
		Reputation: ReputationConfig{
			Enabled:            true,
			BlockThreshold:     70,
			WarnThreshold:      40,
			CacheTTLHours:      4,
			EnableWhois:        true,
			EnableSSLCheck:     true,
			EnableDNSAnalysis:  true,
			EnableContentCheck: true,
			MinDomainAgeDays:   30,
			MaxDomainAgeDays:   365 * 10,
		},
		Whitelist: []string{
			"github.com", "gitlab.com", "google.com", "microsoft.com",
			"apple.com", "cloudflare.com", "localhost",
		},
		Logging: LoggingConfig{
			Level:      "info",
			Format:     "text",
			BlockedLog: true,
			AllowedLog: false,
		},
		System: SystemConfig{
			AutoConfigureDNS: true,
			BackupDNS:        "1.1.1.1",
		},
	}
}

func defaultSuspiciousTLDs() []string {
	return []string{
		".xyz", ".top", ".loan", ".click", ".country", ".stream", ".gdn",
		".mom", ".xin", ".kim", ".cf", ".tk", ".ml", ".ga", ".work", ".party",
		".racing", ".science", ".accountant", ".download", ".faith", ".trade",
		".date", ".bid", ".win", ".review", ".men", ".cricket", ".fit",
	}
}

func defaultBrandKeywords() []string {
	return []string{
		"paypal", "amazon", "microsoft", "apple", "google", "facebook",
		"instagram", "whatsapp", "netflix", "spotify", "github", "gitlab",
		"bitbucket", "atlassian", "slack", "discord", "telegram", "signal",
		"protonmail", "outlook", "office365", "azure", "aws", "cloudflare",
		"digitalocean", "linode", "vultr", "hetzner", "ovh", "scaleway",
		"binance", "coinbase", "kraken", "metamask", "wallet", "bank",
		"chase", "wellsfargo", "bankofamerica", "citi", "hsbc", "santander",
	}
}

func saveDefaultConfig() {
	configDir := filepath.Join(os.Getenv("HOME"), ".config", ConfigDir)
	os.MkdirAll(configDir, 0755)
	configPath = filepath.Join(configDir, "config.yaml")
	data, _ := yaml.Marshal(cfg)
	os.WriteFile(configPath, data, 0644)
	log.Printf("Created default config at %s", configPath)
}

func initRedis() {
	if !cfg.Redis.Enabled {
		log.Println("Redis disabled, using in-memory cache only")
		return
	}
	redisClient = redis.NewClient(&redis.Options{
		Addr: cfg.Redis.Addr,
		DB:   cfg.Redis.DB,
	})
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if err := redisClient.Ping(ctx).Err(); err != nil {
		log.Printf("Redis unavailable, using memory cache: %v", err)
		redisClient = nil
	} else {
		log.Println("Redis connected")
	}
}

func initWhitelist() {
	whitelistSet = make(map[string]bool)
	for _, d := range cfg.Whitelist {
		whitelistSet[strings.ToLower(d)] = true
	}
}

func initHTTPClient() {
	// Use system root CAs for certificate validation (no InsecureSkipVerify)
	client = &http.Client{
		Timeout: 30 * time.Second,
		Transport: &http.Transport{
			TLSClientConfig: &tls.Config{
				// InsecureSkipVerify is intentionally omitted to enforce
				// certificate validation against system trust store.
			},
		},
	}
}

func initReputationEngine() {
	if !cfg.Reputation.Enabled {
		log.Println("Reputation engine: DISABLED")
		return
	}
	repCfg := reputation.Config{
		Enabled:              cfg.Reputation.Enabled,
		BlockThreshold:       cfg.Reputation.BlockThreshold,
		WarnThreshold:        cfg.Reputation.WarnThreshold,
		CacheTTL:             time.Duration(cfg.Reputation.CacheTTLHours) * time.Hour,
		WhoisTimeout:         10 * time.Second,
		HTTPTimeout:          10 * time.Second,
		EnableWhois:          cfg.Reputation.EnableWhois,
		EnableSSLCheck:       cfg.Reputation.EnableSSLCheck,
		EnableDNSAnalysis:    cfg.Reputation.EnableDNSAnalysis,
		EnableContentCheck:   cfg.Reputation.EnableContentCheck,
		TrustedCAOnly:        false,
		MinDomainAgeDays:     cfg.Reputation.MinDomainAgeDays,
		MaxDomainAgeDays:     cfg.Reputation.MaxDomainAgeDays,
	}
	reputationEngine = reputation.NewReputationEngine(repCfg)
	log.Println("Reputation engine: INITIALIZED")
}

func loadBlocklists() {
	var wg sync.WaitGroup
	for _, bl := range cfg.Blocklists {
		wg.Add(1)
		go func(b BlocklistConfig) {
			defer wg.Done()
			fetchBlocklist(b)
		}(bl)
	}
	wg.Wait()
	log.Printf("Loaded %d blocklist entries", len(blocklist))
}

func fetchBlocklist(bl BlocklistConfig) {
	resp, err := client.Get(bl.URL)
	if err != nil {
		log.Printf("Failed to fetch %s: %v", bl.Name, err)
		return
	}
	defer resp.Body.Close()

	if resp.StatusCode != 200 {
		log.Printf("Blocklist %s returned status %d", bl.Name, resp.StatusCode)
		return
	}

	var count int
	switch bl.Format {
	case "csv":
		count = parseCSV(resp.Body, bl)
	case "txt":
		count = parseTXT(resp.Body, bl)
	}

	refreshDur, _ := time.ParseDuration(bl.Refresh)
	expiresAt := time.Now().Add(refreshDur)

	blocklistMu.Lock()
	for domain, entry := range blocklist {
		if entry.Source == bl.Name {
			entry.ExpiresAt = expiresAt
			blocklist[domain] = entry
		}
	}
	blocklistMu.Unlock()

	log.Printf("Blocklist %s: %d entries", bl.Name, count)
}

func parseCSV(r io.Reader, bl BlocklistConfig) int {
	reader := csv.NewReader(r)
	reader.Comma = ','
	reader.Comment = '#'
	reader.FieldsPerRecord = -1

	count := 0
	for {
		record, err := reader.Read()
		if err == io.EOF {
			break
		}
		if err != nil {
			continue
		}
		if len(record) <= bl.Column {
			continue
		}
		domain := extractDomain(record[bl.Column])
		if domain != "" {
			blocklistMu.Lock()
			blocklist[strings.ToLower(domain)] = BlocklistEntry{
				Domain:    domain,
				Source:    bl.Name,
				ExpiresAt: time.Now().Add(24 * time.Hour),
			}
			blocklistMu.Unlock()
			count++
		}
	}
	return count
}

func parseTXT(r io.Reader, bl BlocklistConfig) int {
	data, _ := io.ReadAll(r)
	lines := strings.Split(string(data), "\n")
	count := 0
	for _, line := range lines {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		domain := extractDomain(line)
		if domain != "" {
			blocklistMu.Lock()
			blocklist[strings.ToLower(domain)] = BlocklistEntry{
				Domain:    domain,
				Source:    bl.Name,
				ExpiresAt: time.Now().Add(24 * time.Hour),
			}
			blocklistMu.Unlock()
			count++
		}
	}
	return count
}

func extractDomain(input string) string {
	input = strings.TrimSpace(input)
	input = strings.TrimPrefix(input, "http://")
	input = strings.TrimPrefix(input, "https://")
	input = strings.TrimPrefix(input, "www.")
	
	if idx := strings.Index(input, "/"); idx != -1 {
		input = input[:idx]
	}
	if idx := strings.Index(input, ":"); idx != -1 {
		input = input[:idx]
	}
	
	domain := strings.ToLower(input)
	if isValidDomain(domain) {
		return domain
	}
	return ""
}

func isValidDomain(domain string) bool {
	if len(domain) > 253 || len(domain) == 0 {
		return false
	}
	labels := strings.Split(domain, ".")
	for _, label := range labels {
		if len(label) == 0 || len(label) > 63 {
			return false
		}
		if !regexp.MustCompile(`^[a-z0-9-]+$`).MatchString(label) {
			return false
		}
		if strings.HasPrefix(label, "-") || strings.HasSuffix(label, "-") {
			return false
		}
	}
	return len(labels) >= 2
}

func startBlocklistRefresh() {
	ticker := time.NewTicker(1 * time.Hour)
	go func() {
		for range ticker.C {
			loadBlocklists()
			cleanupExpired()
		}
	}()
}

func cleanupExpired() {
	now := time.Now()
	blocklistMu.Lock()
	defer blocklistMu.Unlock()
	for domain, entry := range blocklist {
		if now.After(entry.ExpiresAt) {
			delete(blocklist, domain)
		}
	}
}

func handleDNSRequest(w dns.ResponseWriter, r *dns.Msg) {
	msg := new(dns.Msg)
	msg.SetReply(r)
	msg.Authoritative = false
	msg.RecursionAvailable = true

	for _, q := range r.Question {
		domain := strings.ToLower(strings.TrimSuffix(q.Name, "."))
		
		if isWhitelisted(domain) {
			forwardUpstream(w, r)
			incrementStats("allowed")
			return
		}

		// Check blocklists first (fast path)
		if isBlocked(domain) {
			logBlocked(domain, q.Name, "blocklist")
			msg.Rcode = dns.RcodeNameError
			w.WriteMsg(msg)
			incrementStats("blocked")
			return
		}

		// Check heuristics
		if cfg.Heuristics.Enabled && checkHeuristics(domain) {
			logBlocked(domain, q.Name, "heuristic")
			msg.Rcode = dns.RcodeNameError
			w.WriteMsg(msg)
			incrementStats("blocked")
			return
		}

		// Check reputation engine (for unknown domains)
		if reputationEngine != nil {
			ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
			score, err := reputationEngine.Analyze(ctx, domain)
			cancel()
			
			if err == nil && score.IsBlocked {
				logBlocked(domain, q.Name, fmt.Sprintf("reputation:%.0f", score.Score))
				msg.Rcode = dns.RcodeNameError
				w.WriteMsg(msg)
				incrementStats("threat")
				return
			}
		}

		forwardUpstream(w, r)
		incrementStats("allowed")
		return
	}
}

func isWhitelisted(domain string) bool {
	for wl := range whitelistSet {
		if domain == wl || strings.HasSuffix(domain, "."+wl) {
			return true
		}
	}
	return false
}

func isBlocked(domain string) bool {
	blocklistMu.RLock()
	defer blocklistMu.RUnlock()
	
	if _, ok := blocklist[domain]; ok {
		return true
	}
	
	labels := strings.Split(domain, ".")
	for i := 1; i < len(labels); i++ {
		parent := strings.Join(labels[i:], ".")
		if _, ok := blocklist[parent]; ok {
			return true
		}
	}
	return false
}

func checkHeuristics(domain string) bool {
	// Punycode check
	if cfg.Heuristics.PunycodeCheck && strings.Contains(domain, "xn--") {
		return true
	}

	// Suspicious TLD
	for _, tld := range cfg.Heuristics.SuspiciousTLDs {
		if strings.HasSuffix(domain, tld) {
			return true
		}
	}

	// Brand keyword in subdomain (not main domain)
	labels := strings.Split(domain, ".")
	if len(labels) >= 3 {
		subdomain := strings.Join(labels[:len(labels)-2], ".")
		mainDomain := strings.Join(labels[len(labels)-2:], ".")
		for _, brand := range cfg.Heuristics.BrandKeywords {
			if strings.Contains(subdomain, brand) {
				brandDomain := brand + "." + strings.Split(mainDomain, ".")[1]
				if mainDomain != brandDomain && !strings.HasSuffix(mainDomain, "."+brandDomain) {
					return true
				}
			}
		}
	}

	// Subdomain depth
	if len(labels) > cfg.Heuristics.MaxSubdomainDepth {
		return true
	}

	// Entropy check on longest label
	maxEntropy := 0.0
	for _, label := range labels {
		if e := shannonEntropy(label); e > maxEntropy {
			maxEntropy = e
		}
	}
	if maxEntropy > cfg.Heuristics.EntropyThreshold {
		return true
	}

	return false
}

func shannonEntropy(s string) float64 {
	freq := make(map[rune]int)
	for _, r := range s {
		freq[r]++
	}
	entropy := 0.0
	length := float64(len(s))
	for _, count := range freq {
		p := float64(count) / length
		entropy -= p * math.Log2(p)
	}
	return entropy
}

func forwardUpstream(w dns.ResponseWriter, r *dns.Msg) {
	for _, upstream := range upstreamAddrs {
		conn, err := net.DialTimeout("udp", upstream, timeout)
		if err != nil {
			continue
		}
		defer conn.Close()

		co := &dns.Conn{Conn: conn}
		co.SetWriteDeadline(time.Now().Add(timeout))
		co.SetReadDeadline(time.Now().Add(timeout))

		if err := co.WriteMsg(r); err != nil {
			continue
		}
		resp, err := co.ReadMsg()
		if err != nil {
			continue
		}
		w.WriteMsg(resp)
		return
	}
	msg := new(dns.Msg)
	msg.SetReply(r)
	msg.Rcode = dns.RcodeServerFailure
	w.WriteMsg(msg)
}

func logBlocked(domain, original, reason string) {
	if !cfg.Logging.BlockedLog {
		return
	}
	log.Printf("BLOCKED: %s (query: %s) reason: %s", domain, original, reason)
}

func testReputation(domain string) {
	if reputationEngine == nil {
		log.Fatal("Reputation engine not initialized. Enable in config.")
	}
	ctx := context.Background()
	score, err := reputationEngine.Analyze(ctx, domain)
	if err != nil {
		log.Fatalf("Reputation analysis failed: %v", err)
	}

	data, _ := json.MarshalIndent(score, "", "  ")
	fmt.Println(string(data))
	
	fmt.Printf("\n=== SUMMARY ===\n")
	fmt.Printf("Domain: %s\n", score.Domain)
	fmt.Printf("Score: %.1f/100\n", score.Score)
	fmt.Printf("Risk Level: %s\n", score.RiskLevel)
	fmt.Printf("Blocked: %v\n", score.IsBlocked)
	if score.IsBlocked {
		fmt.Printf("Block Reason: %s\n", score.BlockReason)
	}
	fmt.Printf("\nFactors:\n")
	for _, f := range score.Factors {
		fmt.Printf("  %s: %.1f (weight: %.0f) - %s\n", f.Name, f.Value, f.Weight, f.Description)
	}
}

// System DNS configuration (same as before)
func configureSystemDNS(enable bool) error {
	switch runtime.GOOS {
	case "linux":
		return configureLinuxDNS(enable)
	case "darwin":
		return configureMacOSDNS(enable)
	case "windows":
		return configureWindowsDNS(enable)
	default:
		return fmt.Errorf("unsupported OS: %s", runtime.GOOS)
	}
}

func configureLinuxDNS(enable bool) error {
	if _, err := exec.LookPath("resolvectl"); err == nil {
		return configureSystemdResolved(enable)
	}
	if _, err := exec.LookPath("nmcli"); err == nil {
		return configureNetworkManager(enable)
	}
	return configureResolvConf(enable)
}

func configureSystemdResolved(enable bool) error {
	if enable {
		originalDNS = getCurrentSystemdDNS()
		cmd := exec.Command("resolvectl", "dns", "", "127.0.0.1:5353")
		return cmd.Run()
	}
	if len(originalDNS) > 0 {
		args := append([]string{"resolvectl", "dns", ""}, originalDNS...)
		cmd := exec.Command(args[0], args[1:]...)
		return cmd.Run()
	}
	return exec.Command("resolvectl", "revert", "").Run()
}

func configureNetworkManager(enable bool) error {
	if enable {
		out, _ := exec.Command("nmcli", "-t", "-f", "NAME,TYPE", "con", "show", "--active").Output()
		lines := strings.Split(string(out), "\n")
		for _, line := range lines {
			parts := strings.Split(line, ":")
			if len(parts) == 2 && (parts[1] == "802-3-ethernet" || parts[1] == "802-11-wireless") {
				originalDNS = getCurrentNMDNS(parts[0])
				cmd := exec.Command("nmcli", "con", "mod", parts[0], "ipv4.dns", "127.0.0.1", "ipv4.ignore-auto-dns", "yes")
				if err := cmd.Run(); err != nil {
					return err
				}
				return exec.Command("nmcli", "con", "up", parts[0]).Run()
			}
		}
	} else if len(originalDNS) > 0 {
		out, _ := exec.Command("nmcli", "-t", "-f", "NAME,TYPE", "con", "show", "--active").Output()
		lines := strings.Split(string(out), "\n")
		for _, line := range lines {
			parts := strings.Split(line, ":")
			if len(parts) == 2 {
				args := append([]string{"nmcli", "con", "mod", parts[0], "ipv4.dns"}, originalDNS...)
				args = append(args, "ipv4.ignore-auto-dns", "no")
				exec.Command(args[0], args[1:]...).Run()
				exec.Command("nmcli", "con", "up", parts[0]).Run()
			}
		}
	}
	return nil
}

func configureResolvConf(enable bool) error {
	resolvConf := "/etc/resolv.conf"
	if enable {
		data, _ := os.ReadFile(resolvConf)
		originalDNS = []string{string(data)}
		content := "# Generated by antiphish-dns\nnameserver 127.0.0.1\noptions edns0 trust-ad\n"
		return os.WriteFile(resolvConf, []byte(content), 0644)
	} else if len(originalDNS) > 0 {
		return os.WriteFile(resolvConf, []byte(originalDNS[0]), 0644)
	}
	return nil
}

func getCurrentSystemdDNS() []string {
	_, _ = exec.Command("resolvectl", "status").Output()
	return []string{}
}

func getCurrentNMDNS(connName string) []string {
	out, _ := exec.Command("nmcli", "-g", "ipv4.dns", "con", "show", connName).Output()
	dns := strings.TrimSpace(string(out))
	if dns != "" && dns != "--" {
		return strings.Split(dns, ",")
	}
	return []string{}
}

func configureMacOSDNS(enable bool) error {
	out, _ := exec.Command("networksetup", "-listallnetworkservices").Output()
	services := strings.Split(string(out), "\n")
	var primaryService string
	for _, s := range services {
		s = strings.TrimSpace(s)
		if s != "" && !strings.HasPrefix(s, "*") {
			out2, _ := exec.Command("networksetup", "-getinfo", s).Output()
			if strings.Contains(string(out2), "IP address") && !strings.Contains(string(out2), "IP address: (none)") {
				primaryService = s
				break
			}
		}
	}
	if primaryService == "" {
		return fmt.Errorf("no active network service found")
	}

	if enable {
		originalDNS, _ = getCurrentMacOSDNS(primaryService)
		return exec.Command("networksetup", "-setdnsservers", primaryService, "127.0.0.1").Run()
	} else if len(originalDNS) > 0 {
		args := append([]string{"networksetup", "-setdnsservers", primaryService}, originalDNS...)
		return exec.Command(args[0], args[1:]...).Run()
	}
	return exec.Command("networksetup", "-setdnsservers", primaryService, "Empty").Run()
}

func getCurrentMacOSDNS(service string) ([]string, error) {
	out, err := exec.Command("networksetup", "-getdnsservers", service).Output()
	if err != nil {
		return nil, err
	}
	dns := strings.TrimSpace(string(out))
	if dns == "There aren't any DNS servers set on" || dns == "" {
		return []string{}, nil
	}
	return strings.Split(dns, "\n"), nil
}

func configureWindowsDNS(enable bool) error {
	interfaces := []string{"Wi-Fi", "Ethernet", "Ethernet0", "Wi-Fi0"}
	var targetInterface string
	for _, iface := range interfaces {
		out, _ := exec.Command("netsh", "interface", "ipv4", "show", "dns", iface).Output()
		if !strings.Contains(string(out), "The system cannot find the file specified") {
			targetInterface = iface
			break
		}
	}
	if targetInterface == "" {
		return fmt.Errorf("no network interface found")
	}

	if enable {
		originalDNS = getCurrentWindowsDNS(targetInterface)
		cmd := exec.Command("netsh", "interface", "ipv4", "set", "dns", targetInterface, "static", "127.0.0.1", "primary")
		return cmd.Run()
	} else if len(originalDNS) > 0 {
		for i, dns := range originalDNS {
			arg := "primary"
			if i > 0 {
				arg = "add"
			}
			exec.Command("netsh", "interface", "ipv4", "set", "dns", targetInterface, arg, dns).Run()
		}
	} else {
		return exec.Command("netsh", "interface", "ipv4", "set", "dns", targetInterface, "dhcp").Run()
	}
	return nil
}

func getCurrentWindowsDNS(iface string) []string {
	out, _ := exec.Command("netsh", "interface", "ipv4", "show", "dns", iface).Output()
	lines := strings.Split(string(out), "\n")
	var dns []string
	for _, line := range lines {
		line = strings.TrimSpace(line)
		if strings.HasPrefix(line, "Statically Configured DNS Servers:") || strings.HasPrefix(line, "DNS Servers configured through DHCP:") {
			continue
		}
		if net.ParseIP(line) != nil {
			dns = append(dns, line)
		}
	}
	return dns
}

// Service management (same as before)
func installService() {
	switch runtime.GOOS {
	case "linux":
		installLinuxService()
	case "darwin":
		installMacOSService()
	case "windows":
		installWindowsService()
	default:
		log.Fatalf("Service installation not supported on %s", runtime.GOOS)
	}
}

func installLinuxService() {
	exe, _ := os.Executable()
	service := fmt.Sprintf(`[Unit]
Description=Anti-Phish DNS Proxy
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
ExecStart=%s -config %s
Restart=on-failure
RestartSec=5
StandardOutput=journal
StandardError=journal
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
AmbientCapabilities=CAP_NET_BIND_SERVICE

[Install]
WantedBy=multi-user.target
`, exe, configPath)

	path := "/etc/systemd/system/antiphish-dns.service"
	if err := os.WriteFile(path, []byte(service), 0644); err != nil {
		log.Fatalf("Failed to write service file: %v", err)
	}
	exec.Command("systemctl", "daemon-reload").Run()
	exec.Command("systemctl", "enable", "antiphish-dns").Run()
	exec.Command("systemctl", "start", "antiphish-dns").Run()
	log.Println("Service installed and started. Use 'systemctl status antiphish-dns' to check.")
}

func installMacOSService() {
	exe, _ := os.Executable()
	plist := fmt.Sprintf(`<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>com.antiphish.dns</string>
    <key>ProgramArguments</key>
    <array>
        <string>%s</string>
        <string>-config</string>
        <string>%s</string>
    </array>
    <key>RunAtLoad</key>
    <true/>
    <key>KeepAlive</key>
    <true/>
    <key>StandardOutPath</key>
    <string>/var/log/antiphish-dns.log</string>
    <key>StandardErrorPath</key>
    <string>/var/log/antiphish-dns.error.log</string>
</dict>
</plist>
`, exe, configPath)

	path := "/Library/LaunchDaemons/com.antiphish.dns.plist"
	if err := os.WriteFile(path, []byte(plist), 0644); err != nil {
		log.Fatalf("Failed to write plist: %v", err)
	}
	exec.Command("launchctl", "load", path).Run()
	log.Println("Service installed. Use 'sudo launchctl list | grep antiphish' to check.")
}

func installWindowsService() {
	exe, _ := os.Executable()
	cmd := exec.Command("sc.exe", "create", "AntiPhishDNS", "binPath=", exe+" -config "+configPath, "start=", "auto", "DisplayName=", "Anti-Phish DNS Proxy")
	if err := cmd.Run(); err != nil {
		log.Fatalf("Failed to create service: %v", err)
	}
	exec.Command("sc.exe", "start", "AntiPhishDNS").Run()
	log.Println("Service installed and started. Use 'sc query AntiPhishDNS' to check.")
}

func uninstallService() {
	switch runtime.GOOS {
	case "linux":
		exec.Command("systemctl", "stop", "antiphish-dns").Run()
		exec.Command("systemctl", "disable", "antiphish-dns").Run()
		os.Remove("/etc/systemd/system/antiphish-dns.service")
		exec.Command("systemctl", "daemon-reload").Run()
	case "darwin":
		exec.Command("launchctl", "unload", "/Library/LaunchDaemons/com.antiphish.dns.plist").Run()
		os.Remove("/Library/LaunchDaemons/com.antiphish.dns.plist")
	case "windows":
		exec.Command("sc.exe", "stop", "AntiPhishDNS").Run()
		exec.Command("sc.exe", "delete", "AntiPhishDNS").Run()
	}
	log.Println("Service uninstalled.")
}

func showStatus() {
	switch runtime.GOOS {
	case "linux":
		exec.Command("systemctl", "status", "antiphish-dns").Run()
	case "darwin":
		exec.Command("launchctl", "list").Run()
	case "windows":
		exec.Command("sc.exe", "query", "AntiPhishDNS").Run()
	}
}

