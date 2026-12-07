package antiphish.device

# Device posture assessment policies

default posture = "unknown"

# Posture levels: healthy, degraded, unhealthy, unknown
posture = "healthy" {
    healthy_checks
}

posture = "degraded" {
    degraded_checks
    not healthy_checks
}

posture = "unhealthy" {
    unhealthy_checks
}

# =============================================================================
# HEALTH CHECKS
# =============================================================================

healthy_checks {
    # OS fully patched (within 14 days)
    input.os.patch_age_days <= 14
    
    # EDR running and healthy
    input.edr.running == true
    input.edr.healthy == true
    
    # Disk encryption enabled
    input.disk.encrypted == true
    
    # TPM 2.0 present and owned
    input.tpm.version == "2.0"
    input.tpm.owned == true
    
    # Firewall enabled
    input.firewall.enabled == true
    
    # Auto-updates enabled
    input.updates.auto == true
    
    # Screen lock enabled
    input.screenlock.enabled == true
    
    # No root/jailbreak
    input.integrity.rooted == false
}

degraded_checks {
    # OS patch within 30 days
    input.os.patch_age_days <= 30
    
    # EDR running but maybe not latest
    input.edr.running == true
    
    # Disk encryption enabled
    input.disk.encrypted == true
    
    # TPM present (any version)
    input.tpm.present == true
    
    # Firewall enabled
    input.firewall.enabled == true
}

unhealthy_checks {
    # OS severely outdated
    input.os.patch_age_days > 60
    
    # OR EDR not running
    input.edr.running == false
    
    # OR Disk not encrypted
    input.disk.encrypted == false
    
    # OR No TPM
    input.tpm.present == false
    
    # OR Firewall disabled
    input.firewall.enabled == false
    
    # OR Root/jailbreak detected
    input.integrity.rooted == true
}

# =============================================================================
# COMPLIANCE CHECKS
# =============================================================================

compliant_frameworks = frameworks {
    frameworks := []
    
    # SOC 2 Type II requirements
    frameworks := frameworks + ["soc2"] {
        input.disk.encrypted == true
        input.firewall.enabled == true
        input.screenlock.enabled == true
        input.updates.auto == true
        input.edr.running == true
        input.audit.logging == true
    }
    
    # ISO 27001 requirements
    frameworks := frameworks + ["iso27001"] {
        input.disk.encrypted == true
        input.access.control == "rbac"
        input.audit.logging == true
        input.backup.enabled == true
        input.incident.response == true
    }
    
    # NIST 800-53 requirements
    frameworks := frameworks + ["nist800-53"] {
        input.tpm.version == "2.0"
        input.disk.encrypted == true
        input.edr.running == true
        input.audit.logging == true
        input.config.management == true
    }
}

# =============================================================================
# RISK SCORE (0-100, lower is better)
# =============================================================================

risk_score = score {
    base := 0
    
    # OS patch age contribution (0-30)
    base := base + patch_score
    
    # EDR contribution (0-25)
    base := base + edr_score
    
    # Encryption contribution (0-20)
    base := base + encryption_score
    
    # TPM contribution (0-10)
    base := base + tpm_score
    
    # Firewall contribution (0-10)
    base := base + firewall_score
    
    # Integrity contribution (0-5)
    base := base + integrity_score
    
    score := base
}

patch_score = 0 { input.os.patch_age_days <= 7 }
patch_score = 5 { input.os.patch_age_days <= 14 }
patch_score = 10 { input.os.patch_age_days <= 30 }
patch_score = 20 { input.os.patch_age_days <= 60 }
patch_score = 30 { input.os.patch_age_days > 60 }

edr_score = 0 { input.edr.running == true; input.edr.healthy == true }
edr_score = 10 { input.edr.running == true; input.edr.healthy == false }
edr_score = 25 { input.edr.running == false }

encryption_score = 0 { input.disk.encrypted == true }
encryption_score = 20 { input.disk.encrypted == false }

tpm_score = 0 { input.tpm.version == "2.0"; input.tpm.owned == true }
tpm_score = 5 { input.tpm.present == true }
tpm_score = 10 { input.tpm.present == false }

firewall_score = 0 { input.firewall.enabled == true }
firewall_score = 10 { input.firewall.enabled == false }

integrity_score = 0 { input.integrity.rooted == false }
integrity_score = 5 { input.integrity.rooted == true }
