package main

import (
	"context"
	"crypto/tls"
	"encoding/csv"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/redis/go-redis/v9"
	"gopkg.in/yaml.v3"
)

const (
	Version = "1.0.0"
)

type Config struct {
	Redis      RedisConfig      `yaml:"redis"`
	Feeds      []FeedConfig     `yaml:"feeds"`
	Output     OutputConfig     `yaml:"output"`
	Schedule   ScheduleConfig   `yaml:"schedule"`
	Enrichment EnrichmentConfig `yaml:"enrichment"`
}

type RedisConfig struct {
	Addr      string `yaml:"addr"`
	DB        int    `yaml:"db"`
	KeyPrefix string `yaml:"key_prefix"`
	Enabled   bool   `yaml:"enabled"`
}

type FeedConfig struct {
	Name           string   `yaml:"name"`
	URL            string   `yaml:"url"`
	Format         string   `yaml:"format"`          // csv, txt, json, stix
	Column         int      `yaml:"column"`          // for CSV
	IndicatorField string   `yaml:"indicator_field"` // for JSON/STIX
	TypeField      string   `yaml:"type_field"`      // for JSON/STIX
	ConfidenceField string  `yaml:"confidence_field"`
	Refresh        string   `yaml:"refresh"`
	Headers        map[string]string `yaml:"headers"`
	Enabled        bool     `yaml:"enabled"`
	Tags           []string `yaml:"tags"`
}

type OutputConfig struct {
	RedisKeys   []string `yaml:"redis_keys"`
	FilePath    string   `yaml:"file_path"`
	Format      string   `yaml:"format"` // json, csv
}

type ScheduleConfig struct {
	Interval   string `yaml:"interval"`
	StartDelay string `yaml:"start_delay"`
	Jitter     string `yaml:"jitter"`
}

type EnrichmentConfig struct {
	Enabled        bool   `yaml:"enabled"`
	WHOISAPI       string `yaml:"whois_api"`
	VirusTotalAPI  string `yaml:"virustotal_api"`
	AbuseCHAPI     string `yaml:"abuse_ch_api"`
	CacheTTL       string `yaml:"cache_ttl"`
}

type ThreatIndicator struct {
	Value       string            `json:"value"`
	Type        string            `json:"type"`        // domain, url, ip, hash
	Confidence  float64           `json:"confidence"`  // 0-100
	Source      string            `json:"source"`
	Tags        []string          `json:"tags"`
	FirstSeen   time.Time         `json:"first_seen"`
	LastSeen    time.Time         `json:"last_seen"`
	Metadata    map[string]string `json:"metadata"`
	Enrichment  *EnrichmentData   `json:"enrichment,omitempty"`
}

type EnrichmentData struct {
	WHOIS      *WHOISInfo      `json:"whois,omitempty"`
	GeoIP      *GeoIPInfo      `json:"geoip,omitempty"`
	Reputation *ReputationInfo `json:"reputation,omitempty"`
}

type WHOISInfo struct {
	Registrar       string    `json:"registrar"`
	CreationDate    time.Time `json:"creation_date"`
	ExpiryDate      time.Time `json:"expiry_date"`
	PrivacyProtected bool     `json:"privacy_protected"`
}

type GeoIPInfo struct {
	Country   string `json:"country"`
	ASN       string `json:"asn"`
	ASNOrg    string `json:"asn_org"`
	IsHosting bool   `json:"is_hosting"`
}

type ReputationInfo struct {
	Score       float64  `json:"score"`
	Categories  []string `json:"categories"`
	Malicious   bool     `json:"malicious"`
}

var (
	cfg         Config
	redisClient *redis.Client
	httpClient  *http.Client
	stats       Stats
	statsMu     sync.Mutex
)

type Stats struct {
	FeedsProcessed   int
	IndicatorsTotal  int
	IndicatorsNew    int
	IndicatorsUpdated int
	Errors           int
	LastRun          time.Time
	Duration         time.Duration
}

func main() {
	log.Printf("Starting Threat Sync v%s", Version)
	
	loadConfig()
	initClients()
	
	// Initial sync
	if err := runSync(); err != nil {
		log.Printf("Initial sync failed: %v", err)
	}
	
	// Schedule periodic syncs
	interval, _ := time.ParseDuration(cfg.Schedule.Interval)
	if interval == 0 {
		interval = 1 * time.Hour
	}
	
	startDelay, _ := time.ParseDuration(cfg.Schedule.StartDelay)
	time.Sleep(startDelay)
	
	ticker := time.NewTicker(interval)
	defer ticker.Stop()
	
	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	
	for {
		select {
		case <-ticker.C:
			if err := runSync(); err != nil {
				log.Printf("Sync failed: %v", err)
			}
		case <-sigCh:
			log.Println("Shutting down...")
			printFinalStats()
			return
		}
	}
}

func loadConfig() {
	data, err := os.ReadFile("config.yaml")
	if err != nil {
		// Default config
		cfg = defaultConfig()
		saveDefaultConfig()
		return
	}
	if err := yaml.Unmarshal(data, &cfg); err != nil {
		log.Fatalf("Failed to parse config: %v", err)
	}
	
	// Set defaults
	if cfg.Redis.KeyPrefix == "" {
		cfg.Redis.KeyPrefix = "threat:"
	}
	if cfg.Schedule.Interval == "" {
		cfg.Schedule.Interval = "1h"
	}
}

func defaultConfig() Config {
	return Config{
		Redis: RedisConfig{
			Addr:      "localhost:6379",
			DB:        0,
			KeyPrefix: "threat:",
			Enabled:   true,
		},
		Feeds: []FeedConfig{
			{
				Name:     "phishtank",
				URL:      "https://data.phishtank.com/data/online-valid.csv",
				Format:   "csv",
				Column:   1,
				Refresh:  "6h",
				Enabled:  true,
				Tags:     []string{"phishing", "verified"},
			},
			{
				Name:     "openphish",
				URL:      "https://openphish.com/feed.txt",
				Format:   "txt",
				Refresh:  "6h",
				Enabled:  true,
				Tags:     []string{"phishing", "real-time"},
			},
			{
				Name:     "urlhaus",
				URL:      "https://urlhaus.abuse.ch/downloads/csv_online/",
				Format:   "csv",
				Column:   2,
				Refresh:  "1h",
				Enabled:  true,
				Tags:     []string{"malware", "url"},
			},
			{
				Name:     "abuse_ch_feodo",
				URL:      "https://feodotracker.abuse.ch/downloads/ipblocklist.csv",
				Format:   "csv",
				Column:   0,
				Refresh:  "1h",
				Enabled:  true,
				Tags:     []string{"botnet", "c2", "ip"},
			},
			{
				Name:     "abuse_ch_sslbl",
				URL:      "https://sslbl.abuse.ch/blacklist/sslipblacklist.csv",
				Format:   "csv",
				Column:   0,
				Refresh:  "1h",
				Enabled:  true,
				Tags:     []string{"ssl", "malware", "ip"},
			},
			{
				Name:     "alienvault_otx",
				URL:      "https://reputation.alienvault.com/reputation.data",
				Format:   "txt",
				Refresh:  "6h",
				Enabled:  true,
				Tags:     []string{"reputation", "ip"},
			},
		},
		Output: OutputConfig{
			RedisKeys: []string{"indicators:domain", "indicators:url", "indicators:ip"},
			FilePath:  "/data/threat-indicators.json",
			Format:    "json",
		},
		Schedule: ScheduleConfig{
			Interval:   "1h",
			StartDelay: "10s",
			Jitter:     "5m",
		},
		Enrichment: EnrichmentConfig{
			Enabled:  false,
			CacheTTL: "24h",
		},
	}
}

func saveDefaultConfig() {
	data, _ := yaml.Marshal(cfg)
	os.WriteFile("config.yaml", data, 0644)
	log.Println("Created default config.yaml")
}

func initClients() {
	// Redis
	if cfg.Redis.Enabled {
		redisClient = redis.NewClient(&redis.Options{
			Addr: cfg.Redis.Addr,
			DB:   cfg.Redis.DB,
		})
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if err := redisClient.Ping(ctx).Err(); err != nil {
			log.Printf("Redis unavailable: %v", err)
			redisClient = nil
		} else {
			log.Println("Redis connected")
		}
	}
	
	// HTTP client
	// Validate certificates against system trust store.
	// InsecureSkipVerify is intentionally omitted to enforce TLS validation.
	httpClient = &http.Client{
		Timeout: 30 * time.Second,
		Transport: &http.Transport{
			TLSClientConfig: &tls.Config{
				// InsecureSkipVerify omitted intentionally
			},
		},
	}
}

func runSync() error {
	start := time.Now()
	log.Println("Starting threat feed sync...")
	
	var wg sync.WaitGroup
	errCh := make(chan error, len(cfg.Feeds))
	
	for _, feed := range cfg.Feeds {
		if !feed.Enabled {
			continue
		}
		wg.Add(1)
		go func(f FeedConfig) {
			defer wg.Done()
			if err := processFeed(f); err != nil {
				errCh <- fmt.Errorf("feed %s: %w", f.Name, err)
			}
		}(feed)
	}
	
	wg.Wait()
	close(errCh)
	
	for err := range errCh {
		log.Printf("Feed error: %v", err)
		statsMu.Lock()
		stats.Errors++
		statsMu.Unlock()
	}
	
	// Write to file if configured
	if cfg.Output.FilePath != "" {
		writeIndicatorsToFile()
	}
	
	statsMu.Lock()
	stats.FeedsProcessed++
	stats.LastRun = time.Now()
	stats.Duration = time.Since(start)
	statsMu.Unlock()
	
	log.Printf("Sync completed in %v. Total indicators: %d, New: %d, Updated: %d",
		stats.Duration, stats.IndicatorsTotal, stats.IndicatorsNew, stats.IndicatorsUpdated)
	
	return nil
}

func processFeed(feed FeedConfig) error {
	log.Printf("Processing feed: %s", feed.Name)
	
	req, _ := http.NewRequest("GET", feed.URL, nil)
	for k, v := range feed.Headers {
		req.Header.Set(k, v)
	}
	req.Header.Set("User-Agent", "Mini-SWG-ThreatSync/1.0")
	
	resp, err := httpClient.Do(req)
	if err != nil {
		return fmt.Errorf("fetch failed: %w", err)
	}
	defer resp.Body.Close()
	
	if resp.StatusCode != 200 {
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	
	var indicators []ThreatIndicator
	switch feed.Format {
	case "csv":
		indicators = parseCSV(resp.Body, feed)
	case "txt":
		indicators = parseTXT(resp.Body, feed)
	case "json":
		indicators = parseJSON(resp.Body, feed)
	case "stix":
		indicators = parseSTIX(resp.Body, feed)
	default:
		return fmt.Errorf("unknown format: %s", feed.Format)
	}
	
	// Store indicators
	stored := storeIndicators(feed.Name, indicators)
	
	statsMu.Lock()
	stats.IndicatorsTotal += len(indicators)
	stats.IndicatorsNew += stored.new
	stats.IndicatorsUpdated += stored.updated
	statsMu.Unlock()
	
	log.Printf("Feed %s: %d indicators (%d new, %d updated)", feed.Name, len(indicators), stored.new, stored.updated)
	return nil
}

func parseCSV(r io.Reader, feed FeedConfig) []ThreatIndicator {
	reader := csv.NewReader(r)
	reader.Comma = ','
	reader.Comment = '#'
	reader.FieldsPerRecord = -1
	reader.LazyQuotes = true
	
	var indicators []ThreatIndicator
	for {
		record, err := reader.Read()
		if err == io.EOF {
			break
		}
		if err != nil {
			continue
		}
		if len(record) <= feed.Column {
			continue
		}
		
		value := strings.TrimSpace(record[feed.Column])
		if value == "" {
			continue
		}
		
		indicator := parseIndicator(value, feed)
		if indicator != nil {
			indicators = append(indicators, *indicator)
		}
	}
	return indicators
}

func parseTXT(r io.Reader, feed FeedConfig) []ThreatIndicator {
	data, _ := io.ReadAll(r)
	lines := strings.Split(string(data), "\n")
	
	var indicators []ThreatIndicator
	for _, line := range lines {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		
		indicator := parseIndicator(line, feed)
		if indicator != nil {
			indicators = append(indicators, *indicator)
		}
	}
	return indicators
}

func parseJSON(r io.Reader, feed FeedConfig) []ThreatIndicator {
	data, _ := io.ReadAll(r)
	
	var indicators []ThreatIndicator
	
	// Try different JSON structures
	var raw interface{}
	if err := json.Unmarshal(data, &raw); err != nil {
		return indicators
	}
	
	switch v := raw.(type) {
	case []interface{}:
		for _, item := range v {
			if ind := parseJSONItem(item, feed); ind != nil {
				indicators = append(indicators, *ind)
			}
		}
	case map[string]interface{}:
		// Check for common structures
		if urls, ok := v["urls"].([]interface{}); ok {
			for _, item := range urls {
				if ind := parseJSONItem(item, feed); ind != nil {
					indicators = append(indicators, *ind)
				}
			}
		} else if objects, ok := v["objects"].([]interface{}); ok {
			for _, item := range objects {
				if ind := parseJSONItem(item, feed); ind != nil {
					indicators = append(indicators, *ind)
				}
			}
		}
	}
	return indicators
}

func parseJSONItem(item interface{}, feed FeedConfig) *ThreatIndicator {
	m, ok := item.(map[string]interface{})
	if !ok {
		return nil
	}
	
	value := ""
	indType := "unknown"
	
	// Try indicator field
	if feed.IndicatorField != "" {
		if v, ok := m[feed.IndicatorField].(string); ok {
			value = v
		}
	}
	
	// Try type field
	if feed.TypeField != "" {
		if v, ok := m[feed.TypeField].(string); ok {
			indType = v
		}
	}
	_ = indType  // suppress unused warning
	
	// Auto-detect if not specified
	if value == "" {
		for _, field := range []string{"url", "domain", "hostname", "ip", "value", "indicator"} {
			if v, ok := m[field].(string); ok && v != "" {
				value = v
				break
			}
		}
	}
	
	if value == "" {
		return nil
	}
	
	return parseIndicator(value, feed)
}

func parseSTIX(r io.Reader, feed FeedConfig) []ThreatIndicator {
	// Simplified STIX parsing - would need full STIX library for production
	return parseJSON(r, feed)
}

func parseIndicator(value string, feed FeedConfig) *ThreatIndicator {
	value = strings.TrimSpace(value)
	value = strings.TrimPrefix(value, "http://")
	value = strings.TrimPrefix(value, "https://")
	value = strings.TrimPrefix(value, "www.")
	
	// Extract domain from URL
	if idx := strings.Index(value, "/"); idx != -1 {
		value = value[:idx]
	}
	if idx := strings.Index(value, ":"); idx != -1 {
		value = value[:idx]
	}
	
	value = strings.ToLower(value)
	
	// Determine type
	indType := "domain"
	if isIP(value) {
		indType = "ip"
	} else if strings.Contains(value, "/") || strings.Contains(value, "?") {
		indType = "url"
	}
	
	// Validate
	if indType == "domain" && !isValidDomain(value) {
		return nil
	}
	if indType == "ip" && !isIP(value) {
		return nil
	}
	
	now := time.Now()
	return &ThreatIndicator{
		Value:      value,
		Type:       indType,
		Confidence: 80, // Default confidence
		Source:     feed.Name,
		Tags:       feed.Tags,
		FirstSeen:  now,
		LastSeen:   now,
		Metadata: map[string]string{
			"feed": feed.Name,
		},
	}
}

func isIP(value string) bool {
	parts := strings.Split(value, ".")
	if len(parts) != 4 {
		return false
	}
	for _, p := range parts {
		if len(p) == 0 || len(p) > 3 {
			return false
		}
		for _, c := range p {
			if c < '0' || c > '9' {
				return false
			}
		}
	}
	return true
}

func isValidDomain(domain string) bool {
	if len(domain) > 253 || len(domain) == 0 {
		return false
	}
	labels := strings.Split(domain, ".")
	if len(labels) < 2 {
		return false
	}
	for _, label := range labels {
		if len(label) == 0 || len(label) > 63 {
			return false
		}
		for _, c := range label {
			if (c < 'a' || c > 'z') && (c < '0' || c > '9') && c != '-' {
				return false
			}
		}
		if strings.HasPrefix(label, "-") || strings.HasSuffix(label, "-") {
			return false
		}
	}
	return true
}

type StoreResult struct {
	new      int
	updated  int
}

func storeIndicators(source string, indicators []ThreatIndicator) StoreResult {
	result := StoreResult{}
	
	for _, ind := range indicators {
		key := fmt.Sprintf("%sindicators:%s:%s", cfg.Redis.KeyPrefix, ind.Type, ind.Value)
		
		// Check if exists
		existing := false
		if redisClient != nil {
			ctx := context.Background()
			exists, _ := redisClient.Exists(ctx, key).Result()
			existing = exists > 0
		}
		
		// Update last seen
		ind.LastSeen = time.Now()
		if existing {
			ind.FirstSeen = getFirstSeen(key)
			result.updated++
		} else {
			result.new++
		}
		
		// Store in Redis
		if redisClient != nil {
			data, _ := json.Marshal(ind)
			ctx := context.Background()
			redisClient.Set(ctx, key, data, 30*24*time.Hour) // 30 days TTL
			
			// Also add to type-specific sets for fast lookup
			setKey := fmt.Sprintf("%sindicators:%s", cfg.Redis.KeyPrefix, ind.Type)
			redisClient.SAdd(ctx, setKey, ind.Value)
			redisClient.Expire(ctx, setKey, 30*24*time.Hour)
		}
	}
	
	return result
}

func getFirstSeen(key string) time.Time {
	if redisClient == nil {
		return time.Now()
	}
	ctx := context.Background()
	data, err := redisClient.Get(ctx, key).Result()
	if err != nil {
		return time.Now()
	}
	var ind ThreatIndicator
	if json.Unmarshal([]byte(data), &ind) == nil {
		return ind.FirstSeen
	}
	return time.Now()
}

func writeIndicatorsToFile() {
	if redisClient == nil {
		return
	}
	
	ctx := context.Background()
	var allIndicators []ThreatIndicator
	
	for _, keyPattern := range cfg.Output.RedisKeys {
		fullPattern := cfg.Redis.KeyPrefix + keyPattern + ":*"
		keys, _ := redisClient.Keys(ctx, fullPattern).Result()
		
		for _, key := range keys {
			data, err := redisClient.Get(ctx, key).Result()
			if err != nil {
				continue
			}
			var ind ThreatIndicator
			if json.Unmarshal([]byte(data), &ind) == nil {
				allIndicators = append(allIndicators, ind)
			}
		}
	}
	
	file, err := os.Create(cfg.Output.FilePath)
	if err != nil {
		log.Printf("Failed to write indicators file: %v", err)
		return
	}
	defer file.Close()
	
	encoder := json.NewEncoder(file)
	encoder.SetIndent("", "  ")
	encoder.Encode(map[string]interface{}{
		"generated_at": time.Now().Format(time.RFC3339),
		"total":        len(allIndicators),
		"indicators":   allIndicators,
	})
	
	log.Printf("Wrote %d indicators to %s", len(allIndicators), cfg.Output.FilePath)
}

func printFinalStats() {
	statsMu.Lock()
	defer statsMu.Unlock()
	
	log.Println("=== FINAL STATS ===")
	log.Printf("Feeds processed: %d", stats.FeedsProcessed)
	log.Printf("Total indicators: %d", stats.IndicatorsTotal)
	log.Printf("New indicators: %d", stats.IndicatorsNew)
	log.Printf("Updated indicators: %d", stats.IndicatorsUpdated)
	log.Printf("Errors: %d", stats.Errors)
	log.Printf("Last run: %v", stats.LastRun)
	log.Printf("Last duration: %v", stats.Duration)
}

