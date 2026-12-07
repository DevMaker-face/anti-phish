#!/usr/bin/env python3
"""
OPA Enforcer - Enforces OPA policy decisions in mitmproxy
"""
import json
import requests
from mitmproxy import ctx, http

class OPAEnforcer:
    def __init__(self):
        self.opa_url = "http://opa:8181"  # OPA sidecar
        self.enabled = True
        self.timeout = 2.0  # seconds
        
    def request(self, flow: http.HTTPFlow):
        """Enforce policy on request"""
        if not self.enabled:
            return
            
        # Build policy input from flow
        policy_input = self.build_policy_input(flow)
        
        # Query OPA
        decision = self.query_opa(policy_input)
        
        if decision:
            self.enforce_decision(flow, decision)

    def build_policy_input(self, flow: http.HTTPFlow) -> dict:
        """Build OPA input from mitmproxy flow"""
        hostname = flow.request.pretty_host
        url = flow.request.pretty_url
        
        # Extract reputation info from headers (added by content filter)
        rep_header = flow.request.headers.get("X-Content-Analysis")
        reputation = {}
        if rep_header:
            try:
                reputation = json.loads(rep_header)
            except:
                pass
        
        # Extract TLS info from headers (added by TLS inspector)
        tls_info = {
            "inspected": flow.client_conn.tls_established if flow.client_conn else False,
            "cert_valid": flow.request.headers.get("X-SSL-Cert-Subject") != "",
            "pinned": False,  # Would need cert pinning detection
            "san_match": flow.request.headers.get("X-SSL-SAN-Match") == "true",
        }
        
        # Get device posture (would come from agent)
        device_posture = "healthy"  # Default
        
        return {
            "dns": {
                "domain": hostname,
                "blocked": False,  # Would come from DNS proxy
                "source": "proxy"
            },
            "reputation": {
                "score": reputation.get("score", 0),
                "risk_level": reputation.get("risk_level", "unknown"),
                "details": reputation,
            },
            "tls": tls_info,
            "content": {
                "analyzed": "X-Content-Analysis" in flow.request.headers,
                "login_form": reputation.get("has_login_form", False),
                "brand_keywords": reputation.get("brand_keywords", []),
                "suspicious_patterns": reputation.get("suspicious_js", []),
            },
            "device": {
                "posture": device_posture,
                "managed": True,
                "encrypted": True,
                "tpm": True,
            },
            "identity": {
                "user": "local-user",
                "mfa": "phishing-resistant",
                "groups": ["users"],
            },
            "network": {
                "trusted": True,
                "location": "local",
            },
            "context": {
                "timestamp": flow.request.timestamp_start,
                "request_id": flow.id,
            }
        }

    def query_opa(self, input_data: dict) -> dict:
        """Query OPA for decision"""
        try:
            resp = requests.post(
                f"{self.opa_url}/v1/data/antiphish/decision_with_meta",
                json={"input": input_data},
                timeout=self.timeout
            )
            if resp.status_code == 200:
                return resp.json().get("result", {})
        except requests.exceptions.RequestException as e:
            ctx.log.warn(f"OPA query failed: {e}")
        except Exception as e:
            ctx.log.error(f"OPA error: {e}")
        return None

    def enforce_decision(self, flow: http.HTTPFlow, decision: dict):
        """Enforce OPA decision on flow"""
        action = decision.get("action", "allow")
        reason = decision.get("reason", "")
        metadata = decision.get("metadata", {})
        
        # Add decision headers
        flow.request.headers["X-Policy-Action"] = action
        flow.request.headers["X-Policy-Reason"] = reason
        
        ctx.log.info(f"Policy decision for {flow.request.pretty_host}: {action} - {reason}")
        
        if action == "deny":
            # Block request
            ctx.log.warn(f"BLOCKING {flow.request.pretty_host}: {reason}")
            flow.response = http.Response.make(
                403,
                json.dumps({
                    "error": "Blocked by security policy",
                    "reason": reason,
                    "action": "deny"
                }).encode(),
                {"Content-Type": "application/json"}
            )
            
        elif action == "isolate":
            # Redirect to isolation (RBI) - would need integration
            ctx.log.warn(f"ISOLATING {flow.request.pretty_host}: {reason}")
            # For now, add header for downstream handling
            flow.request.headers["X-Isolate"] = "true"
            flow.request.headers["X-Isolate-Reason"] = reason
            
        elif action == "challenge":
            # Require step-up authentication
            ctx.log.warn(f"CHALLENGE {flow.request.pretty_host}: {reason}")
            flow.request.headers["X-Challenge"] = "true"
            flow.request.headers["X-Challenge-Reason"] = reason
            
        elif action == "warn":
            # Log warning but allow
            ctx.log.warn(f"WARNING {flow.request.pretty_host}: {reason}")
            flow.request.headers["X-Warning"] = reason

addons = [OPAEnforcer()]
