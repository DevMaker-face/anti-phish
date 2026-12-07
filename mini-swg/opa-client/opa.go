package opaclient

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"time"
)

// OPAClient communicates with Open Policy Agent
type OPAClient struct {
	baseURL    string
	httpClient *http.Client
	policyPath string
}

// Decision represents a policy decision
type Decision struct {
	Action   string                 `json:"action"`   // allow, deny, isolate, challenge, warn
	Reason   string                 `json:"reason"`
	Metadata map[string]interface{} `json:"metadata,omitempty"`
}

// Input represents the policy input document
type Input map[string]interface{}

// NewOPAClient creates a new OPA client
func NewOPAClient(baseURL, policyPath string) *OPAClient {
	return &OPAClient{
		baseURL: baseURL,
		httpClient: &http.Client{
			Timeout: 5 * time.Second,
		},
		policyPath: policyPath,
	}
}

// Decide evaluates a policy decision
func (c *OPAClient) Decide(ctx context.Context, path string, input Input) (*Decision, error) {
	url := fmt.Sprintf("%s/v1/data/%s", c.baseURL, path)
	
	body, err := json.Marshal(map[string]interface{}{
		"input": input,
	})
	if err != nil {
		return nil, fmt.Errorf("marshal input: %w", err)
	}
	
	req, err := http.NewRequestWithContext(ctx, "POST", url, bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("create request: %w", err)
	}
	req.Header.Set("Content-Type", "application/json")
	
	resp, err := c.httpClient.Do(req)
	if err != nil {
		return nil, fmt.Errorf("request failed: %w", err)
	}
	defer resp.Body.Close()
	
	respBody, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, fmt.Errorf("read response: %w", err)
	}
	
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("OPA error %d: %s", resp.StatusCode, string(respBody))
	}
	
	var result struct {
		Result *Decision `json:"result"`
	}
	if err := json.Unmarshal(respBody, &result); err != nil {
		return nil, fmt.Errorf("unmarshal result: %w", err)
	}
	
	if result.Result == nil {
		// Try alternative response format
		var altResult struct {
			Result json.RawMessage `json:"result"`
		}
		if err := json.Unmarshal(respBody, &altResult); err == nil {
			var decision Decision
			if err := json.Unmarshal(altResult.Result, &decision); err == nil {
				return &decision, nil
			}
		}
		return &Decision{Action: "allow", Reason: "no decision"}, nil
	}
	
	return result.Result, nil
}

// DecidePhishing evaluates the phishing policy
func (c *OPAClient) DecidePhishing(ctx context.Context, input Input) (*Decision, error) {
	return c.Decide(ctx, "antiphish/decision", input)
}

// DecidePhishingWithMeta evaluates the phishing policy with metadata
func (c *OPAClient) DecidePhishingWithMeta(ctx context.Context, input Input) (*Decision, error) {
	return c.Decide(ctx, "antiphish/decision_with_meta", input)
}

// DecideNetwork evaluates the network policy
func (c *OPAClient) DecideNetwork(ctx context.Context, input Input) (*Decision, error) {
	return c.Decide(ctx, "antiphish/network/egress", input)
}

// DecideDevice evaluates the device posture policy
func (c *OPAClient) DecideDevice(ctx context.Context, input Input) (*Decision, error) {
	return c.Decide(ctx, "antiphish/device/posture", input)
}

// Health checks OPA health
func (c *OPAClient) Health(ctx context.Context) error {
	req, _ := http.NewRequestWithContext(ctx, "GET", c.baseURL+"/health", nil)
	resp, err := c.httpClient.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	return nil
}

// BundleStatus checks loaded bundles
func (c *OPAClient) BundleStatus(ctx context.Context) (map[string]interface{}, error) {
	req, _ := http.NewRequestWithContext(ctx, "GET", c.baseURL+"/v1/bundles", nil)
	resp, err := c.httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	
	var result map[string]interface{}
	if err := json.NewDecoder(resp.Body).Decode(&result); err != nil {
		return nil, err
	}
	return result, nil
}

// PolicyLoader loads policies from filesystem into OPA
type PolicyLoader struct {
	client *OPAClient
}

// NewPolicyLoader creates a new policy loader
func NewPolicyLoader(client *OPAClient) *PolicyLoader {
	return &PolicyLoader{client: client}
}

// LoadPolicy loads a policy file into OPA via the bundles API
func (l *PolicyLoader) LoadPolicy(ctx context.Context, policyPath, packageName string) error {
	// This would typically use the OPA bundles API or file watching
	// For now, we rely on OPA's --watch flag
	return nil
}

// DecisionBuilder helps build policy input
type DecisionBuilder struct {
	input Input
}

// NewDecisionBuilder creates a new decision builder
func NewDecisionBuilder() *DecisionBuilder {
	return &DecisionBuilder{
		input: make(Input),
	}
}

func (b *DecisionBuilder) WithDNS(domain string, blocked bool, source string) *DecisionBuilder {
	b.input["dns"] = map[string]interface{}{
		"domain":  domain,
		"blocked": blocked,
		"source":  source,
	}
	return b
}

func (b *DecisionBuilder) WithReputation(score float64, riskLevel string, factors []interface{}, details map[string]interface{}) *DecisionBuilder {
	b.input["reputation"] = map[string]interface{}{
		"score":       score,
		"risk_level":  riskLevel,
		"factors":     factors,
		"details":     details,
	}
	return b
}

func (b *DecisionBuilder) WithTLS(inspected, certValid, pinned, sanMatch bool) *DecisionBuilder {
	b.input["tls"] = map[string]interface{}{
		"inspected":    inspected,
		"cert_valid":   certValid,
		"pinned":       pinned,
		"san_match":    sanMatch,
	}
	return b
}

func (b *DecisionBuilder) WithContent(analyzed, loginForm bool, brandKeywords []string, suspiciousPatterns []string) *DecisionBuilder {
	b.input["content"] = map[string]interface{}{
		"analyzed":             analyzed,
		"login_form":           loginForm,
		"brand_keywords":       brandKeywords,
		"suspicious_patterns":  suspiciousPatterns,
	}
	return b
}

func (b *DecisionBuilder) WithDevice(posture string, managed, encrypted, tpm bool) *DecisionBuilder {
	b.input["device"] = map[string]interface{}{
		"posture":    posture,
		"managed":    managed,
		"encrypted":  encrypted,
		"tpm":        tpm,
	}
	return b
}

func (b *DecisionBuilder) WithIdentity(user, mfa string, groups []string) *DecisionBuilder {
	b.input["identity"] = map[string]interface{}{
		"user":   user,
		"mfa":    mfa,
		"groups": groups,
	}
	return b
}

func (b *DecisionBuilder) WithNetwork(trusted bool, location string) *DecisionBuilder {
	b.input["network"] = map[string]interface{}{
		"trusted":  trusted,
		"location": location,
	}
	return b
}

func (b *DecisionBuilder) WithContext(requestID string) *DecisionBuilder {
	b.input["context"] = map[string]interface{}{
		"timestamp":   time.Now().Format(time.RFC3339),
		"request_id":  requestID,
	}
	return b
}

func (b *DecisionBuilder) Build() Input {
	return b.input
}
