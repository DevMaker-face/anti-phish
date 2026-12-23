package com.example.data.engine

import com.example.data.model.ThreatEvent

/**
 * High-performance, memory-efficient threat deduplication engine.
 * Ensures consistent, deterministic deduplication across all ingest paths (DNS VPN,
 * SafeLinkGuard, CallScreening, NotificationListener, and manual URL/SMS scans).
 *
 * Core rule:
 * "no debe duplicar amenazas si proveedor a la enuncia y el b igual se queda con la mas antigua siempre que sea la misma"
 * If provider A and provider B both report the same target, the system preserves:
 * 1) The OLDEST timestamp (minOf(a.timestampMillis, b.timestampMillis)).
 * 2) The earliest reporting provider source.
 * 3) The higher risk severity (critical > high > medium > low > clean).
 * 4) The stricter defensive action (blocked > denied > isolated > challenged > warned > allowed).
 * 5) The maximum threat score (maxOf(a.score, b.score)).
 */
object ThreatDeduplicator {

    private val severityRanks = mapOf(
        "critical" to 5,
        "high" to 4,
        "medium" to 3,
        "low" to 2,
        "clean" to 1
    )

    private val actionRanks = mapOf(
        "blocked" to 6,
        "denied" to 5,
        "isolated" to 4,
        "challenged" to 3,
        "warned" to 2,
        "allowed" to 1
    )

    /**
     * Normalizes a target string (domain, URL, phone number, or CVE) into a uniform canonical key.
     * Prevents false duplicates caused by trailing slashes, protocol schemes, 'www.' prefixes,
     * query strings, ports, case differences, or localized phone spacing/dashes.
     */
    fun normalizeTargetKey(rawTarget: String, threatType: String = ""): String {
        val trimmed = rawTarget.trim()
        if (trimmed.isEmpty()) return ""

        // 1. CVE identifier normalization (e.g. "cve-2024-1234" -> "CVE-2024-1234")
        if (trimmed.startsWith("cve-", ignoreCase = true)) {
            return trimmed.uppercase()
        }

        // 2. Phone number normalization (E.164 canonical key)
        val isLikelyPhone = threatType.startsWith("tel", ignoreCase = true) ||
            threatType.startsWith("vishing", ignoreCase = true) ||
            threatType.startsWith("stir", ignoreCase = true) ||
            threatType.startsWith("smishing", ignoreCase = true) ||
            (trimmed.length in 7..20 && trimmed.all { it.isDigit() || it == '+' || it == ' ' || it == '-' || it == '(' || it == ')' || it == '.' })

        if (isLikelyPhone) {
            val e164 = SmishingAnalyzer.normalizeToE164(trimmed)
            if (e164.isNotBlank() && e164.length >= 8) {
                return e164
            }
        }

        // 3. Web domain / URL normalization
        val extractedDomain = ReputationEngine.extractDomain(trimmed)
        if (extractedDomain.isNotBlank() && extractedDomain.contains('.')) {
            return extractedDomain.lowercase().trimEnd('.')
        }

        // 4. Fallback: clean lowercase string
        return trimmed.lowercase()
    }

    /**
     * Compares two severity labels and returns the one with higher threat severity.
     */
    fun pickHigherSeverity(sevA: String, sevB: String): String {
        val rankA = severityRanks[sevA.lowercase()] ?: 0
        val rankB = severityRanks[sevB.lowercase()] ?: 0
        return if (rankA >= rankB) sevA else sevB
    }

    /**
     * Compares two defensive actions and returns the stricter action.
     */
    fun pickStricterAction(actA: String, actB: String): String {
        val rankA = actionRanks[actA.lowercase()] ?: 0
        val rankB = actionRanks[actB.lowercase()] ?: 0
        return if (rankA >= rankB) actA else actB
    }

    /**
     * Merges two detections of the same threat according to the oldest-precedence rule:
     * - Preserves the oldest discovery timestamp.
     * - Attributes to the earliest announcing provider.
     * - Elevates severity to highest risk and action to strictest enforcement.
     */
    fun mergeTwoEvents(existing: ThreatEvent, incoming: ThreatEvent): ThreatEvent {
        val isExistingOlderOrEqual = existing.timestampMillis <= incoming.timestampMillis
        val oldestTs = minOf(existing.timestampMillis, incoming.timestampMillis)
        val earliestSource = if (isExistingOlderOrEqual) existing.source else incoming.source
        val higherSeverity = pickHigherSeverity(existing.severity, incoming.severity)
        val stricterAction = pickStricterAction(existing.action, incoming.action)
        val maxScore = maxOf(existing.score, incoming.score)

        val preferredReason = if (isExistingOlderOrEqual) {
            existing.reason.ifBlank { incoming.reason }
        } else {
            incoming.reason.ifBlank { existing.reason }
        }

        val preferredThreatType = when {
            existing.threatType.contains("blocklist") -> existing.threatType
            incoming.threatType.contains("blocklist") -> incoming.threatType
            isExistingOlderOrEqual -> existing.threatType
            else -> incoming.threatType
        }

        return existing.copy(
            id = if (isExistingOlderOrEqual) existing.id else incoming.id,
            target = if (isExistingOlderOrEqual) existing.target else incoming.target,
            timestampMillis = oldestTs,
            threatType = preferredThreatType,
            severity = higherSeverity,
            action = stricterAction,
            score = maxScore,
            source = earliestSource,
            reason = preferredReason
        )
    }

    /**
     * Inserts an incoming threat event into an existing list with deduplication.
     * Returns a Pair of:
     * - The updated list (with duplicates merged or new event prepended).
     * - Boolean `isNewUniqueThreat`: true if this is a newly discovered target;
     *   false if it was already known and simply updated in-place.
     */
    fun mergeSingleEvent(
        existingList: List<ThreatEvent>,
        incoming: ThreatEvent
    ): Pair<List<ThreatEvent>, Boolean> {
        val incomingKey = normalizeTargetKey(incoming.target, incoming.threatType)
        if (incomingKey.isEmpty()) {
            return (listOf(incoming) + existingList) to true
        }

        val matchIndex = existingList.indexOfFirst {
            normalizeTargetKey(it.target, it.threatType) == incomingKey
        }

        if (matchIndex == -1) {
            // Truly new unique threat
            return (listOf(incoming) + existingList) to true
        }

        // Target already exists: merge in-place preserving oldest timestamp & earliest source
        val existing = existingList[matchIndex]
        val merged = mergeTwoEvents(existing, incoming)
        val updated = existingList.toMutableList()
        updated[matchIndex] = merged
        // Keep list sorted newest-to-oldest for display
        updated.sortByDescending { it.timestampMillis }
        return updated to false
    }

    /**
     * Deduplicates a batch list of threat events (e.g., when syncing background detections,
     * loading saved threats from disk, or merging feeds).
     * Groups events by normalized canonical target key and reduces each group to a single event
     * with the oldest timestamp and earliest source.
     */
    fun deduplicateThreatList(events: List<ThreatEvent>): List<ThreatEvent> {
        if (events.size <= 1) return events

        val grouped = LinkedHashMap<String, MutableList<ThreatEvent>>()
        for (event in events) {
            val key = normalizeTargetKey(event.target, event.threatType)
            val effectiveKey = key.ifEmpty { event.id }
            grouped.getOrPut(effectiveKey) { ArrayList(2) }.add(event)
        }

        val deduplicated = ArrayList<ThreatEvent>(grouped.size)
        for ((_, group) in grouped) {
            if (group.size == 1) {
                deduplicated.add(group[0])
            } else {
                var reduced = group[0]
                for (i in 1 until group.size) {
                    reduced = mergeTwoEvents(reduced, group[i])
                }
                deduplicated.add(reduced)
            }
        }

        // Sort descending by discovery timestamp
        deduplicated.sortByDescending { it.timestampMillis }
        return deduplicated
    }
}
