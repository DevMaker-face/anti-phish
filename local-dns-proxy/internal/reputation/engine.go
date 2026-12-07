package reputation

import (
	"context"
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

type ReputationEngine struct {
	config       Config
	httpClient   *http.Client
	dnsClient    *dns.Client
	cache        *sync.Map
	cacheTTL     time.Duration
	whoisCache   *sync.Map
}

type Config struct {
	Enabled              bool
	BlockThreshold       float64
	WarnThreshold        float64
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
	ContentAPIEndpoint   string
}

type Score struct {
	Domain           string    `json:"domain"`
	Score            float64   `json:"score"`
	RiskLevel        string    `json:"risk_level"`
	Factors          []Factor  `json:"factors"`
	Details          Details   `json:"details"`
	ComputedAt       time.Time `json:"computed_at"`
	ExpiresAt        time.Time `json:"expires_at"`
	IsBlocked        bool      `json:"is_blocked"`
	BlockReason      string    `json:"block_reason,omitempty"`
}

type Factor struct {
	Name        string  `json:"name"`
	Weight      float64 `json:"weight"`
	Value       float64 `json:"value"`
	Description string  `json:"description"`
}

type Details struct {
	DomainAgeDays      int           `json:"domain_age_days,omitempty"`
	SSLCertificate     *SSLInfo      `json:"ssl_certificate,omitempty"`
	DNSRecords         *DNSInfo      `json:"dns_records,omitempty"`
	ContentAnalysis    *ContentInfo  `json:"content_analysis,omitempty"`
	WhoisInfo          *WhoisInfo    `json:"whois_info,omitempty"`
	RedirectChain      []string      `json:"redirect_chain,omitempty"`
	IPReputation       *IPReputation `json:"ip_reputation,omitempty"`
}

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
	HasSCTs          bool      `json:"has_scts"`
}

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
		dnsClient: &dns.Client{Timeout: 5 * time.Second},
		cache:     &sync.Map{},
		cacheTTL:  cfg.CacheTTL,
		whoisCache: &sync.Map{},
	}
}

func (e *ReputationEngine) Analyze(ctx context.Context, domain string) (*Score, error) {
	domain = strings.ToLower(strings.TrimSpace(domain))
	if domain == "" {
		return nil, fmt.Errorf("empty domain")
	}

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

	if e.config.EnableDNSAnalysis {
		wg.Add(1)
		go func() {
			defer wg.Done()
			dnsInfo, err := e.analyzeDNS(ctx, domain)
			if err != nil {
				mu.Lock(); errors = append(errors, err); mu.Unlock()
				return
			}
			mu.Lock(); score.Details.DNSRecords = dnsInfo; mu.Unlock()
		}()
	}

	if e.config.EnableSSLCheck {
		wg.Add(1)
		go func() {
			defer wg.Done()
			sslInfo, err := e.analyzeSSL(ctx, domain)
			if err != nil {
				mu.Lock(); errors = append(errors, err); mu.Unlock()
				return
			}
			mu.Lock(); score.Details.SSLCertificate = sslInfo; mu.Unlock()
		}()
	}

	if e.config.EnableWhois {
		wg.Add(1)
		go func() {
			defer wg.Done()
			whoisInfo, err := e.analyzeWhois(ctx, domain)
			if err != nil {
				mu.Lock(); errors = append(errors, err); mu.Unlock()
				return
			}
			mu.Lock(); score.Details.WhoisInfo = whoisInfo; mu.Unlock()
		}()
	}

	if e.config.EnableContentCheck {
		wg.Add(1)
		go func() {
			defer wg.Done()
			contentInfo, err := e.analyzeContent(ctx, domain)
			if err != nil {
				mu.Lock(); errors = append(errors, err); mu.Unlock()
				return
			}
			mu.Lock(); score.Details.ContentAnalysis = contentInfo; mu.Unlock()
		}()
	}

	wg.Wait()

	e.calculateScore(score)
	score.RiskLevel = e.scoreToRiskLevel(score.Score)
	score.IsBlocked = score.Score >= e.config.BlockThreshold
	if score.IsBlocked {
		score.BlockReason = e.generateBlockReason(score)
	}

	e.cache.Store(domain, score)
	return score, nil
}

func (e *ReputationEngine) analyzeDNS(ctx context.Context, domain string) (*DNSInfo, error) {
	info := &DNSInfo{}
	client := e.dnsClient

	// A record
	msg := new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeA)
	resp, _, err := client.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasA = true
		for _, ans := range resp.Answer {
			if a, ok := ans.(*dns.A); ok {
				info.TTL = a.Hdr.Ttl
				break
			}
		}
	}

	// AAAA
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeAAAA)
	resp, _, err = client.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasAAAA = true
	}

	// MX
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeMX)
	resp, _, err = client.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasMX = true
	}

	// TXT (SPF, DMARC, DKIM)
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeTXT)
	resp, _, err = client.Exchange(msg, "1.1.1.1:53")
	if err == nil && resp != nil && resp.Rcode == dns.RcodeSuccess {
		info.HasTXT = true
		for _, ans := range resp.Answer {
			if txt, ok := ans.(*dns.TXT); ok {
				for _, t := range txt.Txt {
					if strings.HasPrefix(t, "v=spf1") { info.HasSPF = true }
					if strings.HasPrefix(t, "v=DMARC1") { info.HasDMARC = true }
					if strings.HasPrefix(t, "v=DKIM1") || strings.Contains(t, "k=rsa") { info.HasDKIM = true }
				}
			}
		}
	}

	// NS
	msg = new(dns.Msg)
	msg.SetQuestion(dns.Fqdn(domain), dns.TypeNS)
	resp, _, err = client.Exchange(msg, "1.1.1.1:53")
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

	if info.HasA && info.TTL < 300 && info.NSCount > 4 {
		info.FastFlux = true
	}

	return info, nil
}

func (e *ReputationEngine) resolveCNAMEChain(domain string) ([]string, bool, string) {
	var chain []string
	current := domain
	visited := make(map[string]bool)

	for i := 0; i < 10; i++ {
		if visited[current] { break }
		visited[current] = true

		msg := new(dns.Msg)
		msg.SetQuestion(dns.Fqdn(current), dns.TypeCNAME)
		resp, _, err := e.dnsClient.Exchange(msg, "1.1.1.1:53")
		if err != nil || resp == nil || resp.Rcode != dns.RcodeSuccess { break }

		found := false
		for _, ans := range resp.Answer {
			if cname, ok := ans.(*dns.CNAME); ok {
				chain = append(chain, cname.Target)
				current = cname.Target
				found = true
				break
			}
		}
		if !found { break }
	}

	cloudProviders := map[string]string{
		"cloudfront.net":        "AWS CloudFront",
		"amazonaws.com":         "AWS",
		"azure.com":             "Azure",
		"cloudflare.net":        "Cloudflare",
		"fastly.net":            "Fastly",
		"akamaiedge.net":        "Akamai",
		"googleusercontent.com": "Google Cloud",
		"netlify.app":           "Netlify",
		"vercel-dns.com":        "Vercel",
		"github.io":             "GitHub Pages",
		"gitlab.io":             "GitLab Pages",
		"herokuapp.com":         "Heroku",
		"firebaseapp.com":       "Firebase",
	}

	cloud := false
	provider := ""
	for _, c := range chain {
		for suffix, name := range cloudProviders {
			if strings.HasSuffix(c, suffix) {
				cloud = true; provider = name; break
			}
		}
		if cloud { break }
	}
	return chain, cloud, provider
}

func (e *ReputationEngine) analyzeSSL(ctx context.Context, domain string) (*SSLInfo, error) {
	dialer := &net.Dialer{Timeout: e.config.HTTPTimeout}
	conn, err := tls.DialWithDialer(dialer, "tcp", domain+":443", &tls.Config{
		InsecureSkipVerify: true, ServerName: domain,
	})
	if err != nil { return &SSLInfo{Valid: false}, nil }
	defer conn.Close()

	state := conn.ConnectionState()
	if len(state.PeerCertificates) == 0 { return &SSLInfo{Valid: false}, nil }

	cert := state.PeerCertificates[0]
	info := &SSLInfo{
		Valid:           true,
		Issuer:          cert.Issuer.String(),
		Subject:         cert.Subject.String(),
		NotBefore:       cert.NotBefore,
		NotAfter:        cert.NotAfter,
		DaysUntilExpiry: int(time.Until(cert.NotAfter).Hours() / 24),
		IsSelfSigned:    cert.IsCA && cert.RawSubject != nil && cert.RawIssuer != nil && string(cert.RawSubject) == string(cert.RawIssuer),
		SANs:            cert.DNSNames,
		SignatureAlgo:   cert.SignatureAlgorithm.String(),
		KeySize:         getKeySize(cert),
		HasSCTs:         len(cert.SCTList) > 0,
	}

	for _, org := range cert.Issuer.Organization {
		if strings.Contains(strings.ToLower(org), "let's encrypt") || strings.Contains(strings.ToLower(org), "letsencrypt") {
			info.IsLetEncrypt = true; break
		}
	}
	return info, nil
}

func getKeySize(cert *x509.Certificate) int {
	switch k := cert.PublicKey.(type) {
	case interface{ BitLen() int }: return k.BitLen()
	default: return 0
	}
}

func (e *ReputationEngine) analyzeWhois(ctx context.Context, domain string) (*WhoisInfo, error) {
	if cached, ok := e.whoisCache.Load(domain); ok {
		return cached.(*WhoisInfo), nil
	}

	rdapURL := fmt.Sprintf("https://rdap.org/domain/%s", domain)
	req, _ := http.NewRequestWithContext(ctx, "GET", rdapURL, nil)
	req.Header.Set("Accept", "application/rdap+json")

	resp, err := e.httpClient.Do(req)
	if err != nil { return nil, err }
	defer resp.Body.Close()
	if resp.StatusCode != 200 { return nil, fmt.Errorf("RDAP status: %d", resp.StatusCode) }

	var rdap struct {
		Handle   string `json:"handle"`
		LdhName  string `json:"ldhName"`
		Status   []string `json:"status"`
		Events   []struct { EventAction string `json:"eventAction"`; EventDate string `json:"eventDate"` } `json:"events"`
		Entities []struct { Roles []string `json:"roles"`; VCardArray []interface{} `json:"vcardArray"` } `json:"entities"`
		Nameservers []struct { LdhName string `json:"ldhName"` } `json:"nameservers"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&rdap); err != nil { return nil, err }

	info := &WhoisInfo{Status: rdap.Status}
	for _, ev := range rdap.Events {
		if t, err := time.Parse(time.RFC3339, ev.EventDate); err == nil {
			switch ev.EventAction {
			case "registration": info.CreationDate = t
			case "expiration": info.ExpiryDate = t
			case "last changed": info.UpdatedDate = t
			}
		}
	}

	for _, ent := range rdap.Entities {
		for _, role := range ent.Roles {
			if role == "registrar" && len(ent.VCardArray) > 1 {
				if arr, ok := ent.VCardArray[1].([]interface{}); ok {
					for _, v := range arr {
						if vArr, ok := v.([]interface{}); ok && len(vArr) >= 4 {
							if vArr[0] == "fn" || vArr[0] == "org" {
								info.Registrar = fmt.Sprintf("%v", vArr[3])
							}
						}
					}
				}
			}
			if role == "registrant" && len(ent.VCardArray) > 1 {
				if arr, ok := ent.VCardArray[1].([]interface{}); ok {
					for _, v := range arr {
						if vArr, ok := v.([]interface{}); ok && len(vArr) >= 4 {
							if vArr[0] == "org" { info.RegistrantOrg = fmt.Sprintf("%v", vArr[3]) }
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

	for _, ns := range rdap.Nameservers { info.NameServers = append(info.NameServers, ns.LdhName) }

	privacyKW := []string{"privacy", "proxy", "whoisguard", "domainsbyproxy", "contactprivacy", "private"}
	for _, ns := range info.NameServers {
		for _, kw := range privacyKW {
			if strings.Contains(strings.ToLower(ns), kw) { info.PrivacyProtected = true; break }
		}
		if info.PrivacyProtected { break }
	}
	for _, kw := range privacyKW {
		if strings.Contains(strings.ToLower(info.Registrar), kw) { info.PrivacyProtected = true; break }
	}

	e.whoisCache.Store(domain, info)
	return info, nil
}

func (e *ReputationEngine) analyzeContent(ctx context.Context, domain string) (*ContentInfo, error) {
	url := "https://" + domain
	req, _ := http.NewRequestWithContext(ctx, "GET", url, nil)
	req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; Mini-SWG/1.0)")

	resp, err := e.httpClient.Do(req)
	if err != nil {
		url = "http://" + domain
		req, _ = http.NewRequestWithContext(ctx, "GET", url, nil)
		req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; Mini-SWG/1.0)")
		resp, err = e.httpClient.Do(req)
		if err != nil { return nil, err }
	}
	defer resp.Body.Close()

	limited := io.LimitReader(resp.Body, 1024*1024)
	body, _ := io.ReadAll(limited)
	html := string(body)

	info := &ContentInfo{}
	htmlLower := strings.ToLower(html)

	brands := []string{"paypal","amazon","microsoft","apple","google","facebook","instagram","netflix","github","office365","outlook","azure","aws","binance","coinbase","kraken","metamask","wallet","bank","chase","wellsfargo"}
	for _, b := range brands { if strings.Contains(htmlLower, b) { info.BrandKeywords = append(info.BrandKeywords, b) } }

	if strings.Contains(htmlLower, `type="password"`) || strings.Contains(htmlLower, `type='password'`) { info.HasPasswordField = true }
	if re := regexp.MustCompile(`<form[^>]*action=['\"][^'\"]*(login|signin|auth)`); re.MatchString(htmlLower) { info.HasLoginForm = true }

	if m := regexp.MustCompile(`<title[^>]*>([^<]+)</title>`).FindStringSubmatch(html); len(m) > 1 { info.PageTitle = strings.TrimSpace(m[1]) }
	if m := regexp.MustCompile(`<meta[^>]*name=['\"]description['\"][^>]*content=['\"]([^'\"]+)['\"]`).FindStringSubmatch(html); len(m) > 1 { info.MetaDescription = m[1] }

	info.ScriptCount = len(regexp.MustCompile(`<script[^>]*>`).FindAllString(html, -1))
	info.IframeCount = len(regexp.MustCompile(`<iframe[^>]*>`).FindAllString(html, -1))

	scriptRe := regexp.MustCompile(`<script[^>]*src=['\"]([^'\"]+)['\"]`)
	for _, m := range scriptRe.FindAllStringSubmatch(html, -1) { if len(m) > 1 { info.ExternalScripts = append(info.ExternalScripts, m[1]) } }

	suspicious := []string{`eval\(`, `atob\(`, `btoa\(`, `document\.write\(`, `innerHTML\s*=`, `location\.href\s*=`, `window\.open\(`, `navigator\.sendBeacon`, `crypto\.subtle`, `WebAssembly` }
	for _, p := range suspicious { if matched, _ := regexp.MatchString(p, html); matched { info.SuspiciousPatterns = append(info.SuspiciousPatterns, p) } }

	dlpPatterns := map[string]string{
		"credit_card": `\b(?:\d[ -]*?){13,16}\b`, "ssn": `\b\d{3}-\d{2}-\d{4}\b`,
		"api_key": `(?i)(api[_-]?key|secret[_-]?key|access[_-]?token)['\"]?\s*[:=]\s*['\"]?[a-zA-Z0-9_-]{20,}`,
		"aws_key": `AKIA[0-9A-Z]{16}`, "github_token": `gh[pousr]_[a-zA-Z0-9]{36,}`,
		"private_key": `-----BEGIN (RSA|EC|DSA|OPENSSH) PRIVATE KEY-----`, "jwt": `eyJ[a-zA-Z0-9_-]+\.eyJ[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+`,
	}
	for n, p := range dlpPatterns { re := regexp.MustCompile(p); if m := re.FindAllString(html, -1); len(m) > 0 { info.DLPViolations = append(info.DLPViolations, map[string]string{"type": n, "count": fmt.Sprintf("%d", len(m))}) } }

	return info, nil
}

func (e *ReputationEngine) calculateScore(score *Score) {
	factors := []Factor{}
	totalW, weightedSum := 0.0, 0.0

	// 1. Domain Age (20%)
	if score.Details.WhoisInfo != nil && !score.Details.WhoisInfo.CreationDate.IsZero() {
		age := int(time.Since(score.Details.WhoisInfo.CreationDate).Hours() / 24)
		score.Details.DomainAgeDays = age
		var s float64
		switch { case age < 1: s = 100; case age < 7: s = 80; case age < 30: s = 60; case age < 90: s = 30; case age < 365: s = 15; default: s = 5 }
		factors = append(factors, Factor{"domain_age", 20, s, fmt.Sprintf("Domain age: %d days", age)})
		weightedSum += s * 20; totalW += 20
	} else {
		factors = append(factors, Factor{"domain_age", 15, 70, "WHOIS unavailable"})
		weightedSum += 70 * 15; totalW += 15
	}

	// 2. SSL (15%)
	if score.Details.SSLCertificate != nil && score.Details.SSLCertificate.Valid {
		s := 5.0; desc := "Valid commercial certificate"
		if score.Details.SSLCertificate.IsSelfSigned { s = 90; desc = "Self-signed" }
		else if score.Details.SSLCertificate.DaysUntilExpiry < 0 { s = 80; desc = "Expired" }
		else if score.Details.SSLCertificate.DaysUntilExpiry < 14 { s = 50; desc = "Expiring soon" }
		else if score.Details.SSLCertificate.IsLetEncrypt { s = 10; desc = "Let's Encrypt" }
		if score.Details.SSLCertificate.KeySize > 0 && score.Details.SSLCertificate.KeySize < 2048 { s += 20; desc += " (weak key)" }
		if !score.Details.SSLCertificate.HasSCTs { s += 10; desc += " (no CT logs)" }
		factors = append(factors, Factor{"ssl_certificate", 15, math.Min(s, 100), desc})
		weightedSum += math.Min(s, 100) * 15; totalW += 15
	} else {
		factors = append(factors, Factor{"ssl_certificate", 15, 80, "No valid SSL"})
		weightedSum += 80 * 15; totalW += 15
	}

	// 3. DNS (15%)
	if score.Details.DNSRecords != nil {
		s := 0.0; descs := []string{}
		if !score.Details.DNSRecords.HasMX { s += 20; descs = append(descs, "no MX") }
		if !score.Details.DNSRecords.HasSPF { s += 15; descs = append(descs, "no SPF") }
		if !score.Details.DNSRecords.HasDMARC { s += 15; descs = append(descs, "no DMARC") }
		if score.Details.DNSRecords.NSCount < 2 { s += 15; descs = append(descs, "single NS") }
		if score.Details.DNSRecords.FastFlux { s += 50; descs = append(descs, "fast flux") }
		if score.Details.DNSRecords.IsCNAMEToCloud { s -= 10; descs = append(descs, "cloud: "+score.Details.DNSRecords.CloudProvider) }
		s = math.Max(0, math.Min(s, 100))
		desc := strings.Join(descs, "; ")
		if desc == "" { desc = "DNS normal" }
		factors = append(factors, Factor{"dns_configuration", 15, s, desc})
		weightedSum += s * 15; totalW += 15
	}

	// 4. Content (20%)
	if score.Details.ContentAnalysis != nil {
		s := 0.0; descs := []string{}
		if score.Details.ContentAnalysis.HasLoginForm && score.Details.ContentAnalysis.HasPasswordField { s += 40; descs = append(descs, "login form") }
		if len(score.Details.ContentAnalysis.BrandKeywords) > 0 {
			s += float64(len(score.Details.ContentAnalysis.BrandKeywords)) * 15
			descs = append(descs, fmt.Sprintf("brands: %s", strings.Join(score.Details.ContentAnalysis.BrandKeywords, ", ")))
		}
		if score.Details.ContentAnalysis.IframeCount > 3 { s += 20; descs = append(descs, "excessive iframes") }
		if len(score.Details.ContentAnalysis.SuspiciousPatterns) > 0 { s += float64(len(score.Details.ContentAnalysis.SuspiciousPatterns)) * 10; descs = append(descs, fmt.Sprintf("suspicious JS: %d", len(score.Details.ContentAnalysis.SuspiciousPatterns))) }
		if len(score.Details.ContentAnalysis.BrandKeywords) > 0 {
			dom := strings.ToLower(score.Domain)
			for _, b := range score.Details.ContentAnalysis.BrandKeywords {
				if !strings.Contains(dom, b) { s += 25; descs = append(descs, fmt.Sprintf("brand '%s' in content not domain", b)) }
			}
		}
		s = math.Min(s, 100)
		desc := strings.Join(descs, "; "); if desc == "" { desc = "Content normal" }
		factors = append(factors, Factor{"content_analysis", 20, s, desc})
		weightedSum += s * 20; totalW += 20
	}

	// 5. WHOIS Privacy (10%)
	if score.Details.WhoisInfo != nil && score.Details.WhoisInfo.PrivacyProtected {
		factors = append(factors, Factor{"whois_privacy", 10, 30, "WHOIS privacy"})
		weightedSum += 30 * 10; totalW += 10
	}

	// 6. Registrar (5%)
	if score.Details.WhoisInfo != nil && score.Details.WhoisInfo.Registrar != "" {
		for _, r := range []string{"namecheap","godaddy","porkbun","dynadot","name.silo"} {
			if strings.Contains(strings.ToLower(score.Details.WhoisInfo.Registrar), r) {
				factors = append(factors, Factor{"registrar", 5, 10, "Common disposable registrar"})
				weightedSum += 10 * 5; totalW += 5; break
			}
		}
	}

	if totalW > 0 { score.Score = weightedSum / totalW } else { score.Score = 50 }
	score.Factors = factors
}

func (e *ReputationEngine) scoreToRiskLevel(s float64) string {
	switch { case s >= 80: return "critical"; case s >= 60: return "high"; case s >= 40: return "medium"; case s >= 20: return "low"; default: return "clean" }
}

func (e *ReputationEngine) generateBlockReason(s *Score) string {
	var rs []string
	for _, f := range s.Factors { if f.Value >= 50 { rs = append(rs, fmt.Sprintf("%s (%s)", f.Name, f.Description)) } }
	if len(rs) == 0 { return fmt.Sprintf("Score %.0f >= threshold %.0f", s.Score, e.config.BlockThreshold) }
	return strings.Join(rs, "; ")
}

func (e *ReputationEngine) GetCachedScore(domain string) *Score {
	if cached, ok := e.cache.Load(strings.ToLower(domain)); ok {
		s := cached.(*Score)
		if time.Now().Before(s.ExpiresAt) { return s }
	}
	return nil
}

func (e *ReputationEngine) ClearCache() { e.cache = &sync.Map{}; e.whoisCache = &sync.Map{} }

func (e *ReputationEngine) Stats() map[string]interface{} {
	c, wc := 0, 0
	e.cache.Range(func(_, _ interface{}) bool { c++; return true })
	e.whoisCache.Range(func(_, _ interface{}) bool { wc++; return true })
	return map[string]interface{}{"reputation_cache": c, "whois_cache": wc, "cache_ttl_hours": e.cacheTTL.Hours()}
}
