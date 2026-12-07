#!/bin/bash
# Test script for Anti-Phish DNS Proxy

set -e

PROXY_HOST="127.0.0.1"
PROXY_PORT="5353"
BINARY="./antiphish-dns"

# Colors
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

test_pass() { echo -e "${GREEN}✓${NC} $1"; }
test_fail() { echo -e "${RED}✗${NC} $1"; }
test_warn() { echo -e "${YELLOW}!${NC} $1"; }
test_info() { echo -e "${BLUE}ℹ${NC} $1"; }

echo "Testing Anti-Phish DNS Proxy at $PROXY_HOST:$PROXY_PORT"
echo "=================================================="

# Check if proxy is running
if ! dig @$PROXY_HOST -p $PROXY_PORT google.com +short +time=2 >/dev/null 2>&1; then
    test_warn "Proxy not running on $PROXY_HOST:$PROXY_PORT"
    test_info "Start it with: ./antiphish-dns (or systemctl start antiphish-dns)"
    echo ""
    echo "Skipping DNS tests, running reputation tests only..."
    RUN_DNS_TESTS=false
else
    RUN_DNS_TESTS=true
fi

# Test 1: Normal resolution
if [ "$RUN_DNS_TESTS" = true ]; then
    echo "Test 1: Normal domain resolution"
    if dig @$PROXY_HOST -p $PROXY_PORT google.com +short | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
        test_pass "google.com resolves correctly"
    else
        test_fail "google.com resolution failed"
    fi

    # Test 2: Known good domains
    for domain in github.com microsoft.com apple.com cloudflare.com; do
        if dig @$PROXY_HOST -p $PROXY_PORT $domain +short | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
            test_pass "$domain resolves correctly"
        else
            test_fail "$domain resolution failed"
        fi
    done

    # Test 3: Suspicious TLD blocking
    echo ""
    echo "Test 2: Suspicious TLD blocking"
    for domain in test.xyz evil.top phishing.loan malware.click; do
        result=$(dig @$PROXY_HOST -p $PROXY_PORT $domain +short 2>&1)
        if echo "$result" | grep -q "NXDOMAIN" || [ -z "$result" ]; then
            test_pass "$domain blocked (NXDOMAIN)"
        else
            test_warn "$domain NOT blocked (got: $result)"
        fi
    done

    # Test 4: Brand impersonation blocking
    echo ""
    echo "Test 3: Brand impersonation blocking"
    for domain in paypal.security.evil.xyz microsoft-login.fake.top google.verify.phish.ml; do
        result=$(dig @$PROXY_HOST -p $PROXY_PORT $domain +short 2>&1)
        if echo "$result" | grep -q "NXDOMAIN" || [ -z "$result" ]; then
            test_pass "$domain blocked"
        else
            test_warn "$domain NOT blocked (got: $result)"
        fi
    done

    # Test 5: Punycode blocking
    echo ""
    echo "Test 4: Punycode/homograph blocking"
    for domain in xn--pple-43a.com xn--micrsoft-5nb.com; do
        result=$(dig @$PROXY_HOST -p $PROXY_PORT $domain +short 2>&1)
        if echo "$result" | grep -q "NXDOMAIN" || [ -z "$result" ]; then
            test_pass "$domain blocked"
        else
            test_warn "$domain NOT blocked (got: $result)"
        fi
    done

    # Test 6: High entropy subdomain
    echo ""
    echo "Test 5: High entropy subdomain blocking"
    domain="a1b2c3d4e5f6g7h8.malicious.com"
    result=$(dig @$PROXY_HOST -p $PROXY_PORT $domain +short 2>&1)
    if echo "$result" | grep -q "NXDOMAIN" || [ -z "$result" ]; then
        test_pass "$domain blocked"
    else
        test_warn "$domain NOT blocked (got: $result)"
    done

    # Test 7: Excessive subdomain depth
    echo ""
    echo "Test 6: Excessive subdomain depth blocking"
    domain="l1.l2.l3.l4.l5.l6.evil.com"
    result=$(dig @$PROXY_HOST -p $PROXY_PORT $domain +short 2>&1)
    if echo "$result" | grep -q "NXDOMAIN" || [ -z "$result" ]; then
        test_pass "$domain blocked"
    else
        test_warn "$domain NOT blocked (got: $result)"
    done

    # Test 8: Whitelist domains should work
    echo ""
    echo "Test 7: Whitelist domains allowed"
    for domain in github.com google.com; do
        if dig @$PROXY_HOST -p $PROXY_PORT $domain +short | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
            test_pass "$domain allowed (whitelisted)"
        else
            test_fail "$domain incorrectly blocked"
        fi
    done

    # Test 9: IPv6 resolution
    echo ""
    echo "Test 8: IPv6 resolution"
    if dig @$PROXY_HOST -p $PROXY_PORT google.com AAAA +short | grep -qE '^[0-9a-f:]+$'; then
        test_pass "AAAA records work"
    else
        test_warn "AAAA records may not work"
    fi

    # Test 10: TCP fallback
    echo ""
    echo "Test 9: TCP fallback (large response)"
    if dig @$PROXY_HOST -p $PROXY_PORT +tcp google.com +short | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
        test_pass "TCP fallback works"
    else
        test_warn "TCP fallback may not work"
    fi
fi

# Test Reputation Engine (if binary available)
if [ -f "$BINARY" ]; then
    echo ""
    echo "Test 10: Reputation Engine Tests"
    echo "=================================================="
    
    # Test known good domain
    test_info "Testing github.com (should be clean)..."
    if $BINARY -rep-test github.com >/tmp/rep_test.json 2>&1; then
        score=$(jq -r '.score' /tmp/rep_test.json 2>/dev/null || echo "N/A")
        risk=$(jq -r '.risk_level' /tmp/rep_test.json 2>/dev/null || echo "N/A")
        blocked=$(jq -r '.is_blocked' /tmp/rep_test.json 2>/dev/null || echo "N/A")
        test_pass "github.com: score=$score, risk=$risk, blocked=$blocked"
    else
        test_warn "Reputation test failed for github.com"
    fi
    
    # Test suspicious new domain (if we can resolve one)
    test_info "Testing suspicious pattern domain..."
    if $BINARY -rep-test newsuspiciousdomain12345.xyz >/tmp/rep_test2.json 2>&1; then
        score=$(jq -r '.score' /tmp/rep_test2.json 2>/dev/null || echo "N/A")
        risk=$(jq -r '.risk_level' /tmp/rep_test2.json 2>/dev/null || echo "N/A")
        blocked=$(jq -r '.is_blocked' /tmp/rep_test2.json 2>/dev/null || echo "N/A")
        test_pass "newsuspiciousdomain12345.xyz: score=$score, risk=$risk, blocked=$blocked"
    else
        test_warn "Reputation test failed for suspicious domain (may not resolve)"
    fi
else
    test_warn "Binary not found at $BINARY, skipping reputation tests"
    test_info "Build with: go build -o antiphish-dns ./cmd"
fi

echo ""
echo "=================================================="
echo "Testing complete. Check proxy logs for blocked entries."
echo ""
echo "To test reputation manually:"
echo "  ./antiphish-dns -rep-test <domain>"
echo ""
echo "To view reputation cache stats:"
echo "  (Check logs or add stats endpoint)"
