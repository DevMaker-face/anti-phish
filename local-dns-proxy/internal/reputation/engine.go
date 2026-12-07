package reputation

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/rsa"
	"crypto/tls"
	"crypto/x509"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net"
	"net/http"
	"regexp"
	"strings"
	"sync"
	"time"

	"github.com/miekg/dns"
)

// ReputationEngine scores domain legitimacy
type ReputationEngine struct {
	config       Config
	httpClient   *http.Client
	dnsClient    *dns.Client
	cache        *sync.Map // domain -> *Score
	cacheTTL     time.Duration
	whoisCache   *sync.Map // domain -> *WhoisInfo
}

// Config for reputation engine
type Config struct {
	Enabled              bool
	BlockThreshold       float64 // Score >= this = block (0-100)
	WarnThreshold        float64 // Score >= this = warn
	CacheTTL             time.Duration
	WhoisTimeout         time.Duration
	HTTPTimeout          time.Duration
	EnableWhois          bool
	EnableSSLCheck       bool
	EnableDNSAnalysis    bool
	EnableContentCheck   bool
	TrustedCAOnly        bool
	MinDomainAgeDays     int
	MaxDomainAgeDays     int
	ContentAPIEndpoint   string // Optional external content analysis API
}

// Score represents a domain reputation score
type Score struct {
	Domain           string    `json:"domain"`
	Score            float64   `json:"score"`            // 0-100 (higher = more suspicious)
	RiskLevel        string    `json:"risk_level"`       // "clean", "low", "medium", "high", "critical"
	Factors          []Factor  `json:"factors"`
	Details          Details   `json:"details"`
	ComputedAt       time.Time `json:"computed_at"`
	ExpiresAt        time.Time `json:"expires_at"`
	IsBlocked        bool      `json:"is_blocked"`
	BlockReason      string    `json:"block_reason,omitempty"`
}

// Factor is a scoring factor
type Factor struct {
	Name        string  `json:"name"`
	Weight      float64 `json:"weight"`
	Value       float64 `json:"value"`       // 0-100
	Description string  `json:"description"`
}

// Details contains detailed analysis
type Details struct {
	DomainAgeDays      int           `json:"domain_age_days,omitempty"`
	SSLCertificate     *SSLInfo      `json:"ssl_certificate,omitempty"`
	DNSRecords         *DNSInfo      `json:"dns_records,omitempty"`
	ContentAnalysis    *ContentInfo  `json:"content_analysis,omitempty"`
	WhoisInfo          *WhoisInfo    `json:"whois_info,omitempty"`
	RedirectChain      []string      `json:"redirect_chain,omitempty"`
	IPReputation       *IPReputation `json:"ip_reputation,omitempty"`
}

// SSLInfo contains SSL certificate details
type SSLInfo struct {
	Valid            bool      `json:"valid"`
	Issuer           string    `json:"issuer"`
	Subject          string    `json:"subject"`
	NotBefore        time.Time `json:"not_before"`
	NotAfter         time.Time `json:"not_after"`
	DaysUntilExpiry  int       `json:"days_until_expiry"`
	IsSelfSigned     bool      `json:"is_self_signed"`
	IsLetEncrypt     bool      `json:"is_lets_encrypt"`
	SANs             []string  `json:"sans"`
	SignatureAlgo    string    `json:"signature_algorithm"`
	KeySize          int       `json:"key_size"`
	TransparencyLogs bool      `json:"transparency_logs"`
}

// DNSInfo contains DNS analysis
type DNSInfo struct {
	HasA            bool     `json:"has_a"`
	HasAAAA         bool     `json:"has_aaaa"`
	HasMX           bool     `json:"has_mx"`
	HasTXT          bool     `json:"has_txt"`
	HasSPF          bool     `json:"has_spf"`
	HasDMARC        bool     `json:"has_dmarc"`
	HasDKIM         bool     `json:"has_dkim"`
	Nameservers     []string `json:"nameservers"`
	NSCount         int      `json:"ns_count"`
	CNAMEChain      []string `json:"cname_chain"`
	IsCNAMEToCloud  bool     `json:"is_cname_to_cloud"`
	CloudProvider   string   `json:"cloud_provider,omitempty"`
	TTL             uint32   `json:"ttl"`
	FastFlux        bool     `json:"fast_flux"`
}

// ContentInfo contains content analysis
type ContentInfo struct {
	HasLoginForm       bool     `json:"has_login_form"`
	HasPasswordField   bool     `json:"has_password_field"`
	BrandKeywords      []string `json:"brand_keywords"`
	FaviconHash        string   `json:"favicon_hash"`
	PageTitle          string   `json:"page_title"`
	MetaDescription    string   `json:"meta_description"`
	ScriptCount        int      `json:"script_count"`
	IframeCount        int      `json:"iframe_count"`
	ExternalScripts    []string `json:"external_scripts"`
	SuspiciousPatterns []string `json:"suspicious_patterns"`
}

// WhoisInfo contains WHOIS data
type WhoisInfo struct {
	Registrar          string    `json:"registrar"`
	CreationDate       time.Time `json:"creation_date"`
	ExpiryDate         time.Time `json:"expiry_date"`
	UpdatedDate        time.Time `json:"updated_date"`
	RegistrantOrg      string    `json:"registrant_org"`
	RegistrantCountry  string    `json:"registrant_country"`
	NameServers        []string  `json:"name_servers"`
	Status             []string  `json:"status"`
	PrivacyProtected   bool      `json:"privacy_protected"`
}

// IPReputation contains IP reputation
type IPReputation struct {
	IP               string   `json:"ip"`
	ASN              string   `json:"asn"`
	ASNOrg           string   `json:"asn_org"`
	Country          string   `json:"country"`
	IsHosting        bool     `json:"is_hosting"`
	IsProxy          bool     `json:"is_proxy"`
	IsTor            bool     `json:"is_tor"`
	AbuseConfidence  float64  `json:"abuse_confidence"`
	ThreatTypes      []string `json:"threat_types"`
}

// NewReputationEngine creates a new reputation engine
func NewReputationEngine(cfg Config) *ReputationEngine {
	if cfg.CacheTTL == 0 {
		cfg.CacheTTL = 4 * time.Hour
	}
	if cfg.WhoisTimeout == 0 {
		cfg.WhoisTimeout = 10 * time.Second
	}
	if cfg.HTTPTimeout == 0 {
		cfg.HTTPTimeout = 10 * time.Second
	}
	if cfg.BlockThreshold == 0 {
		cfg.BlockThreshold = 70
	}
	if cfg.WarnThreshold == 0 {
		cfg.WarnThreshold = 40
	}
	if cfg.MinDomainAgeDays == 0 {
		cfg.MinDomainAgeDays = 30
	}
	if cfg.MaxDomainAgeDays == 0 {
		cfg.MaxDomainAgeDays = 365 * 10
	}

	return &ReputationEngine{
		config: cfg,
		httpClient: &http.Client{
			Timeout: cfg.HTTPTimeout,
			Transport: &http.Transport{
				TLSClientConfig: &tls.Config{InsecureSkipVerify: true},
			},
		},
		dnsClient: &dns.Client{
			Timeout: 5 * time.Second,
		},
		cache:      &sync.Map{},
		cacheTTL:   cfg.CacheTTL,
		whoisCache: &sync.Map{},
	}
}

// Analyze performs full reputation analysis on a domain
func (e *ReputationEngine) Analyze(ctx context.Context, domain string) (*Score, error) {
	domain = strings.ToLower(strings.TrimSpace(domain))
	if domain == "" {
		return nil, fmt.Errorf("empty domain")
	}

	// Check cache
	if cached, ok := e.cache.Load(domain); ok {
		score := cached.(*Score)
		if time.Now().Before(score.ExpiresAt) {
			return score, nil
		}
	}

	score := &Score{
		Domain:     domain,
		Factors:    []Factor{},
		Details:    Details{},
		ComputedAt: time.Now(),
		ExpiresAt:  time.Now().Add(e.cacheTTL),
	}

	var wg sync.WaitGroup
	var mu sync.Mutex
	errors := []error{}

	// Run analyses in parallel
	if e.config.EnableDNSAnalysis {
		wg.Add(1)
		go func() {
			defer wg.Done()
			dnsInfo, err := e.analyzeDNS(ctx, domain)
			if err != nil {
				mu.Lock()
				errors = append(errors, err)
				mu.Unlock()
				return
			}
			mu.Lock()
			score.Details.DNSRecords = dnsInfo
			mu.Unlock()
		}()
	}

	if e.config.EnableSSLCheck {
		wg.Add(1)
		go func() {
			defer wg.Done()
			sslInfo, err := e.analyzeSSL(ctx, domain)
			if err != nil {
				mu.Lock()
				errors = append(errors, err)
				mu.Unlock()
				return
			}
			mu.Lock()
			score.Details.SSLCertificate = sslInfo
			mu.Unlock()
		}()
	}

	if e.config.EnableWhois {
		wg.Add(1)
		go func() {
			defer wg.Done()
			whoisInfo, err := e.analyzeWhois(ctx, domain)
			if err != nil {
				mu.Lock()
				errors = append(errors, err)
				mu.Unlock()
				return
			}
			mu.Lock()
			score.Details.WhoisInfo = whoisInfo
			mu.Unlock()
		}()
	}

	if e.config.EnableContentCheck {
		wg.Add(1)
		go func() {
			defer wg.Done()
			contentInfo, err := e.analyzeContent(ctx, domain)
			if err != nil {
				mu.Lock()
				errors = append(errors, err)
				mu.Unlock()
				return
			}
			mu.Lock()
			score.Details.ContentAnalysis = contentInfo
			mu.Unlock()
		}()
	}

	wg.Wait()

	// Calculate score from all factors
	e.calculateScore(score)

	// Determine risk level and block decision
	score.RiskLevel = e.scoreToRiskLevel(score.Score)
	score.IsBlocked = score.Score >= e.config.BlockThreshold
	if score.IsBlocked {
		score.BlockReason = e.generateBlockReason(score)
	}

	// Cache result
	e.cache.Store(domain, score)

	return score, nil
}

// analyzeDNS performs DNS analysis
func (e *ReputationEngine) analyzeDNS(ctx context.Context, domain string) (*DNSInfo, error) {
	info := &DNSInfo{}

	// A record
	msg := new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeA)
	resp, _, err := e.dnsClient.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasA = true
		for _, ans := range resp.Answer {
			if a, ok := ans.(*dns.A); ok {
				info.TTL = a.Hdr.Ttl
				break
			}
		}
	}

	// AAAA record
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeAAAA)
	resp, _, err = e.dnsClient.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasAAAA = true
	}

	// MX record
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeMX)
	resp, _, err = e.dnsClient.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasMX = true
	}

	// TXT records (SPF, DMARC, DKIM)
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeTXT)
	resp, _, err = e.dnsClient.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasTXT = true
		for _, ans := range resp.Answer {
			if txt, ok := ans.(*dns.TXT); ok {
				for _, t := range txt.Txt {
					if strings.HasPrefix(t, "v=spf1") {
						info.HasSPF = true
					}
					if strings.HasPrefix(t, "v=DMARC1") {
						info.HasDMARC = true
					}
					if strings.HasPrefix(t, "v=DKIM1") || strings.Contains(t, "k=rsa") {
						info.HasDKIM = true
					}
				}
			}
		}
	}

	// NS records
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeNS)
	resp, _, err = e.dnsClient.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		for _, ans := range resp.Answer {
			if ns, ok := ans.(*dns.NS); ok {
				info.Nameservers = append(info.Nameservers, ns.Ns)
			}
		}
		info.NSCount = len(info.Nameservers)
	}

	// CNAME chain
	cname, cloud, provider := e.resolveCNAMEChain(domain)
	info.CNAMEChain = cname
	info.IsCNAMEToCloud = cloud
	info.CloudProvider = provider

	// Fast flux detection (multiple A records with low TTL)
	if info.HasA && info.TTL < 300 && info.NSCount > 4 {
		info.FastFlux = true
	}

	return info, nil
}

func (e *ReputationEngine) resolveCNAMEChain(domain string) ([]string, bool, string) {
	var chain []string
	current := domain
	visited := make(map[string]bool)

	for i := 0; i < 10; i++ { // Max 10 hops
		if visited[current] {
			break
		}
		visited[current] = true

		msg := new(dns.Msg)
		msg.SetQuestion(dns.Fqdn(current), dns.TypeCNAME)
		resp, _, err := e.dnsClient.Exchange(msg, "1.1.1.1:53")
		if err != nil || resp == nil || resp.Rcode != dns.RcodeSuccess {
			break
		}

		found := false
		for _, ans := range resp.Answer {
			if cname, ok := ans.(*dns.CNAME); ok {
				chain = append(chain, cname.Target)
				current = cname.Target
				found = true
				break
			}
		}
		if !found {
			break
		}
	}

	// Check if CNAME points to known cloud providers
	cloudProviders := map[string]string{
		"cloudfront.net":       "AWS CloudFront",
		"amazonaws.com":        "AWS",
		"azure.com":            "Azure",
		"cloudflare.net":       "Cloudflare",
		"fastly.net":           "Fastly",
		"akamaiedge.net":       "Akamai",
		"googleusercontent.com": "Google Cloud",
		"netlify.app":          "Netlify",
		"vercel-dns.com":       "Vercel",
		"github.io":            "GitHub Pages",
		"gitlab.io":            "GitLab Pages",
		"herokuapp.com":        "Heroku",
		"firebaseapp.com":      "Firebase",
	}

	cloud := false
	provider := ""
	for _, c := range chain {
		for suffix, name := range cloudProviders {
			if strings.HasSuffix(c, suffix) {
				cloud = true
				provider = name
				break
			}
		}
		if cloud {
			break
		}
	}

	return chain, cloud, provider
}

// analyzeSSL performs SSL certificate analysis
func (e *ReputationEngine) analyzeSSL(ctx context.Context, domain string) (*SSLInfo, error) {
	dialer := &net.Dialer{Timeout: e.config.HTTPTimeout}
	conn, err := tls.DialWithDialer(dialer, "tcp", domain+":443", &tls.Config{
		InsecureSkipVerify: true,
		ServerName:         domain,
	})
	if err != nil {
		return &SSLInfo{Valid: false}, nil
	}
	defer conn.Close()

	state := conn.ConnectionState()
	if len(state.PeerCertificates) == 0 {
		return &SSLInfo{Valid: false}, nil
	}

	cert := state.PeerCertificates[0]
	info := &SSLInfo{
		Valid:           true,
		Issuer:          cert.Issuer.String(),
		Subject:         cert.Subject.String(),
		NotBefore:       cert.NotBefore,
		NotAfter:        cert.NotAfter,
		DaysUntilExpiry: int(time.Until(cert.NotAfter).Hours() / 24),
		IsSelfSigned:    cert.IsCA && bytes.Equal(cert.RawSubject, cert.RawIssuer),
		SANs:            cert.DNSNames,
		SignatureAlgo:   cert.SignatureAlgorithm.String(),
		KeySize:         getKeySize(cert),
		TransparencyLogs: len(cert.SCTList) > 0,
	}

	// Check for Let's Encrypt
	for _, org := range cert.Issuer.Organization {
		if strings.Contains(strings.ToLower(org), "let's encrypt") || strings.Contains(strings.ToLower(org), "letsencrypt") {
			info.IsLetEncrypt = true
			break
		}
	}

	return info, nil
}

func getKeySize(cert *x509.Certificate) int {
	switch k := cert.PublicKey.(type) {
	case *rsa.PublicKey:
		return k.N.BitLen()
	case *ecdsa.PublicKey:
		return k.Params().BitSize
	default:
		return 0
	}
}

// analyzeWhois performs WHOIS lookup via RDAP
func (e *ReputationEngine) analyzeWhois(ctx context.Context, domain string) (*WhoisInfo, error) {
	// Check cache first
	if cached, ok := e.whoisCache.Load(domain); ok {
		return cached.(*WhoisInfo), nil
	}

	// Use RDAP (modern WHOIS replacement)
	rdapURL := fmt.Sprintf("https://rdap.org/domain/%s", domain)
	req, _ := http.NewRequestWithContext(ctx, "GET", rdapURL, nil)
	req.Header.Set("Accept", "application/rdap+json")

	resp, err := e.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()

	if resp.StatusCode != 200 {
		return nil, fmt.Errorf("RDAP status: %d", resp.StatusCode)
	}

	var rdap struct {
		Handle   string `json:"handle"`
		LdhName  string `json:"ldhName"`
		Status   []string `json:"status"`
		Events   []struct {
			EventAction string `json:"eventAction"`
			EventDate   string `json:"eventDate"`
		} `json:"events"`
		Entities []struct {
			Roles      []string      `json:"roles"`
			VCardArray []interface{} `json:"vcardArray"`
		} `json:"entities"`
		Nameservers []struct {
			LdhName string `json:"ldhName"`
		} `json:"nameservers"`
	}

	if err := json.NewDecoder(resp.Body).Decode(&rdap); err != nil {
		return nil, err
	}

	info := &WhoisInfo{
		Status: rdap.Status,
	}

	for _, event := range rdap.Events {
		if t, err := time.Parse(time.RFC3339, event.EventDate); err == nil {
			switch event.EventAction {
			case "registration":
				info.CreationDate = t
			case "expiration":
				info.ExpiryDate = t
			case "last changed":
				info.UpdatedDate = t
			}
		}
	}

	for _, entity := range rdap.Entities {
		for _, role := range entity.Roles {
			if role == "registrar" && len(entity.VCardArray) > 1 {
				if arr, ok := entity.VCardArray[1].([]interface{}); ok {
					for _, v := range arr {
						if vArr, ok := v.([]interface{}); ok && len(vArr) >= 4 {
							if vArr[0] == "fn" || vArr[0] == "org" {
								info.Registrar = fmt.Sprintf("%v", vArr[3])
							}
						}
					}
				}
			}
			if role == "registrant" && len(entity.VCardArray) > 1 {
				if arr, ok := entity.VCardArray[1].([]interface{}); ok {
					for _, v := range arr {
						if vArr, ok := v.([]interface{}); ok && len(vArr) >= 4 {
							if vArr[0] == "org" {
								info.RegistrantOrg = fmt.Sprintf("%v", vArr[3])
							}
							if vArr[0] == "adr" {
								if adr, ok := vArr[3].([]interface{}); ok && len(adr) > 6 {
									info.RegistrantCountry = fmt.Sprintf("%v", adr[6])
								}
							}
						}
					}
				}
			}
		}
	}

	for _, ns := range rdap.Nameservers {
		info.NameServers = append(info.NameServers, ns.LdhName)
	}

	// Check for privacy protection
	privacyKeywords := []string{"privacy", "proxy", "whoisguard", "domainsbyproxy", "contactprivacy", "private"}
	for _, ns := range info.NameServers {
		for _, kw := range privacyKeywords {
			if strings.Contains(strings.ToLower(ns), kw) {
				info.PrivacyProtected = true
				break
			}
		}
		if info.PrivacyProtected {
			break
		}
	}
	// Also check registrar for privacy indicators
	for _, kw := range privacyKeywords {
		if strings.Contains(strings.ToLower(info.Registrar), kw) {
			info.PrivacyProtected = true
			break
		}
	}

	e.whoisCache.Store(domain, info)
	return info, nil
}

// analyzeContent performs basic content analysis
func (e *ReputationEngine) analyzeContent(ctx context.Context, domain string) (*ContentInfo, error) {
	url := "https://" + domain
	req, _ := http.NewRequestWithContext(ctx, "GET", url, nil)
	req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; AntiPhishBot/1.0)")

	resp, err := e.httpClient.Do(req)
	if err != nil {
		// Try HTTP
		url = "http://" + domain
		req, _ = http.NewRequestWithContext(ctx, "GET", url, nil)
		req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; AntiPhishBot/1.0)")
		resp, err = e.httpClient.Do(req)
		if err != nil {
			return nil, err
		}
	}
	defer resp.Body.Close()

	// Limit response size
	limitedReader := io.LimitReader(resp.Body, 1024*1024) // 1MB max
	body, _ := io.ReadAll(limitedReader)
	html := string(body)

	info := &ContentInfo{}

	// Check for login forms
	loginPatterns := []string{
		`<input[^>]*type=["']password["']`,
		`<form[^>]*action=["'][^"']*login`,
		`<form[^>]*action=["'][^"']*signin`,
		`<form[^>]*action=["'][^"']*auth`,
	}
	for _, pattern := range loginPatterns {
		if matched, _ := regexp.MatchString(pattern, html); matched {
			info.HasLoginForm = true
			break
		}
	}

	// Check for password field
	if strings.Contains(html, `type="password"`) || strings.Contains(html, `type='password'`) {
		info.HasPasswordField = true
	}

	// Extract brand keywords
	brands := []string{"paypal", "amazon", "microsoft", "apple", "google", "facebook", "instagram", "netflix", "github", "office365", "outlook", "azure", "aws", "binance", "coinbase", "metamask", "wallet", "bank", "chase", "wellsfargo"}
	foundBrands := []string{}
	lowerHTML := strings.ToLower(html)
	for _, brand := range brands {
		if strings.Contains(lowerHTML, brand) {
			foundBrands = append(foundBrands, brand)
		}
	}
	info.BrandKeywords = foundBrands

	// Extract title
	if matches := regexp.MustCompile(`<title[^>]*>([^<]+)</title>`).FindStringSubmatch(html); len(matches) > 1 {
		info.PageTitle = strings.TrimSpace(matches[1])
	}

	// Extract meta description
	if matches := regexp.MustCompile(`<meta[^>]*name=["']description["'][^>]*content=["']([^"']+)["']`).FindStringSubmatch(html); len(matches) > 1 {
		info.MetaDescription = matches[1]
	}

	// Count scripts and iframes
	info.ScriptCount = len(regexp.MustCompile(`<script[^>]*>`).FindAllString(html, -1))
	info.IframeCount = len(regexp.MustCompile(`<iframe[^>]*>`).FindAllString(html, -1))

	// Extract external scripts
	scriptRegex := regexp.MustCompile(`<script[^>]*src=["']([^"']+)["']`)
	for _, match := range scriptRegex.FindAllStringSubmatch(html, -1) {
		if len(match) > 1 {
			info.ExternalScripts = append(info.ExternalScripts, match[1])
		}
	}

	// Suspicious patterns
	suspiciousPatterns := []string{
		"eval\\(",
		"atob\\(",
		"btoa\\(",
		"document\\.write\\(",
		"innerHTML\\s*=",
		"location\\.href\\s*=",
		"window\\.open\\(",
		"navigator\\.sendBeacon",
		"crypto\\.subtle",
		"WebAssembly",
	}
	for _, pattern := range suspiciousPatterns {
		if matched, _ := regexp.MatchString(pattern, html); matched {
			info.SuspiciousPatterns = append(info.SuspiciousPatterns, pattern)
		}
	}

	return info, nil
}

// calculateScore computes the final reputation score
func (e *ReputationEngine) calculateScore(score *Score) {
	factors := []Factor{}
	totalWeight := 0.0
	weightedSum := 0.0

	// Factor 1: Domain Age (0-100, lower age = higher risk)
	if score.Details.WhoisInfo != nil && !score.Details.WhoisInfo.CreationDate.IsZero() {
		ageDays := int(time.Since(score.Details.WhoisInfo.CreationDate).Hours() / 24)
		score.Details.DomainAgeDays = ageDays

		var ageScore float64
		if ageDays < 1 {
			ageScore = 100
		} else if ageDays < 7 {
			ageScore = 80
		} else if ageDays < 30 {
			ageScore = 60
		} else if ageDays < 90 {
			ageScore = 30
		} else if ageDays < 365 {
			ageScore = 15
		} else {
			ageScore = 5
		}

		weight := 20.0
		factors = append(factors, Factor{
			Name:        "domain_age",
			Weight:      weight,
			Value:       ageScore,
			Description: fmt.Sprintf("Domain age: %d days", ageDays),
		})
		weightedSum += ageScore * weight
		totalWeight += weight
	} else {
		// No WHOIS data = suspicious
		weight := 15.0
		factors = append(factors, Factor{
			Name:        "domain_age",
			Weight:      weight,
			Value:       70,
			Description: "WHOIS data unavailable or privacy protected",
		})
		weightedSum += 70 * weight
		totalWeight += weight
	}

	// Factor 2: SSL Certificate
	if score.Details.SSLCertificate != nil && score.Details.SSLCertificate.Valid {
		sslScore := 0.0
		desc := ""

		if score.Details.SSLCertificate.IsSelfSigned {
			sslScore = 90
			desc = "Self-signed certificate"
		} else if score.Details.SSLCertificate.DaysUntilExpiry < 0 {
			sslScore = 80
			desc = "Certificate expired"
		} else if score.Details.SSLCertificate.DaysUntilExpiry < 14 {
			sslScore = 50
			desc = "Certificate expiring soon"
		} else if score.Details.SSLCertificate.IsLetEncrypt {
			sslScore = 10 // Let's Encrypt is fine but common for phishing
			desc = "Let's Encrypt certificate"
		} else {
			sslScore = 5
			desc = "Valid commercial certificate"
		}

		// Check key size
		if score.Details.SSLCertificate.KeySize > 0 && score.Details.SSLCertificate.KeySize < 2048 {
			sslScore += 20
			desc += " (weak key)"
		}

		// No transparency logs
		if !score.Details.SSLCertificate.TransparencyLogs {
			sslScore += 10
			desc += " (no CT logs)"
		}

		weight := 15.0
		factors = append(factors, Factor{
			Name:        "ssl_certificate",
			Weight:      weight,
			Value:       math.Min(sslScore, 100),
			Description: desc,
		})
		weightedSum += math.Min(sslScore, 100) * weight
		totalWeight += weight
	} else {
		// No SSL or invalid
		weight := 15.0
		factors = append(factors, Factor{
			Name:        "ssl_certificate",
			Weight:      weight,
			Value:       80,
			Description: "No valid SSL certificate",
		})
		weightedSum += 80 * weight
		totalWeight += weight
	}

	// Factor 3: DNS Configuration
	if score.Details.DNSRecords != nil {
		dnsScore := 0.0
		descs := []string{}

		if !score.Details.DNSRecords.HasMX {
			dnsScore += 20
			descs = append(descs, "no MX record")
		}
		if !score.Details.DNSRecords.HasSPF {
			dnsScore += 15
			descs = append(descs, "no SPF")
		}
		if !score.Details.DNSRecords.HasDMARC {
			dnsScore += 15
			descs = append(descs, "no DMARC")
		}
		if score.Details.DNSRecords.NSCount < 2 {
			dnsScore += 15
			descs = append(descs, "single nameserver")
		}
		if score.Details.DNSRecords.FastFlux {
			dnsScore += 50
			descs = append(descs, "fast flux detected")
		}
		if score.Details.DNSRecords.IsCNAMEToCloud {
			dnsScore -= 10 // Legitimate cloud hosting
			descs = append(descs, "hosted on "+score.Details.DNSRecords.CloudProvider)
		}

		dnsScore = math.Max(0, math.Min(dnsScore, 100))

		weight := 15.0
		factors = append(factors, Factor{
			Name:        "dns_configuration",
			Weight:      weight,
			Value:       dnsScore,
			Description: strings.Join(descs, "; ") || "DNS configuration normal",
		})
		weightedSum += dnsScore * weight
		totalWeight += weight
	}

	// Factor 4: Content Analysis
	if score.Details.ContentAnalysis != nil {
		contentScore := 0.0
		descs := []string{}

		if score.Details.ContentAnalysis.HasLoginForm && score.Details.ContentAnalysis.HasPasswordField {
			// Login form on unknown domain = suspicious
			contentScore += 40
			descs = append(descs, "login form detected")
		}

		if len(score.Details.ContentAnalysis.BrandKeywords) > 0 {
			contentScore += float64(len(score.Details.ContentAnalysis.BrandKeywords)) * 15
			descs = append(descs, fmt.Sprintf("brand keywords: %s", strings.Join(score.Details.ContentAnalysis.BrandKeywords, ", ")))
		}

		if score.Details.ContentAnalysis.IframeCount > 3 {
			contentScore += 20
			descs = append(descs, "excessive iframes")
		}

		if len(score.Details.ContentAnalysis.SuspiciousPatterns) > 0 {
			contentScore += float64(len(score.Details.ContentAnalysis.SuspiciousPatterns)) * 10
			descs = append(descs, fmt.Sprintf("suspicious JS patterns: %d", len(score.Details.ContentAnalysis.SuspiciousPatterns)))
		}

		// Check if brand in content but not in domain
		if len(score.Details.ContentAnalysis.BrandKeywords) > 0 {
			domainLower := strings.ToLower(score.Domain)
			for _, brand := range score.Details.ContentAnalysis.BrandKeywords {
				if !strings.Contains(domainLower, brand) {
					contentScore += 25
					descs = append(descs, fmt.Sprintf("brand '%s' in content but not in domain", brand))
				}
			}
		}

		contentScore = math.Min(contentScore, 100)

		weight := 20.0
		factors = append(factors, Factor{
			Name:        "content_analysis",
			Weight:      weight,
			Value:       contentScore,
			Description: strings.Join(descs, "; ") || "Content normal",
		})
		weightedSum += contentScore * weight
		totalWeight += weight
	}

	// Factor 5: Privacy Protected WHOIS
	if score.Details.WhoisInfo != nil && score.Details.WhoisInfo.PrivacyProtected {
		weight := 10.0
		factors = append(factors, Factor{
			Name:        "whois_privacy",
			Weight:      weight,
			Value:       30,
			Description: "WHOIS privacy protection enabled",
		})
		weightedSum += 30 * weight
		totalWeight += weight
	}

	// Factor 6: Registrar Reputation (simplified)
	if score.Details.WhoisInfo != nil && score.Details.WhoisInfo.Registrar != "" {
		suspiciousRegistrars := []string{"namecheap", "godaddy", "porkbun", "dynadot", "name.silo"} // Not inherently bad but common for phishing
		registrarLower := strings.ToLower(score.Details.WhoisInfo.Registrar)
		for _, sr := range suspiciousRegistrars {
			if strings.Contains(registrarLower, sr) {
				weight := 5.0
				factors = append(factors, Factor{
					Name:        "registrar",
					Weight:      weight,
					Value:       10,
					Description: "Registrar commonly used for disposable domains",
				})
				weightedSum += 10 * weight
				totalWeight += weight
				break
			}
		}
	}

	// Calculate final score
	if totalWeight > 0 {
		score.Score = weightedSum / totalWeight
	} else {
		score.Score = 50 // Unknown
	}

	score.Factors = factors
}

// scoreToRiskLevel converts score to risk level
func (e *ReputationEngine) scoreToRiskLevel(score float64) string {
	switch {
	case score >= 80:
		return "critical"
	case score >= 60:
		return "high"
	case score >= 40:
		return "medium"
	case score >= 20:
		return "low"
	default:
		return "clean"
	}
}

// generateBlockReason creates human-readable block reason
func (e *ReputationEngine) generateBlockReason(score *Score) string {
	var reasons []string
	for _, f := range score.Factors {
		if f.Value >= 50 {
			reasons = append(reasons, fmt.Sprintf("%s (%s)", f.Name, f.Description))
		}
	}
	if len(reasons) == 0 {
		return fmt.Sprintf("Reputation score %.0f exceeds threshold %.0f", score.Score, e.config.BlockThreshold)
	}
	return strings.Join(reasons, "; ")
}

// GetCachedScore returns cached score if available
func (e *ReputationEngine) GetCachedScore(domain string) *Score {
	if cached, ok := e.cache.Load(strings.ToLower(domain)); ok {
		s := cached.(*Score)
		if time.Now().Before(s.ExpiresAt) {
			return s
		}
	}
	return nil
}

// ClearCache clears the reputation cache
func (e *ReputationEngine) ClearCache() {
	e.cache = &sync.Map{}
	e.whoisCache = &sync.Map{}
}

// Stats returns cache statistics
func (e *ReputationEngine) Stats() map[string]interface{} {
	count := 0
	e.cache.Range(func(_, _ interface{}) bool {
		count++
		return true
	})
	whoisCount := 0
	e.whoisCache.Range(func(_, _ interface{}) bool {
		whoisCount++
		return true
	})
	return map[string]interface{}{
		"reputation_cache_entries": count,
		"whois_cache_entries":      whoisCount,
		"cache_ttl_hours":          e.cacheTTL.Hours(),
	}
}
