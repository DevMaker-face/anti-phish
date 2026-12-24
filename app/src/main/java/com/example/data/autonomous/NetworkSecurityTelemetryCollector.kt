package com.example.data.autonomous

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.data.engine.SecurityPocTestSites
import com.example.data.model.ThreatEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Privacy-safe, non-root, Google Play compliant device network/port/communications
 * security telemetry collector (API 24-36+).
 *
 * Inspects:
 * 1) Active network capabilities & transport (Wi-Fi/Cellular/VPN/captive portal/validation).
 * 2) LinkProperties (DNS servers, Private DNS status, HTTP Proxy host/port for MITM detection).
 * 3) Loopback (127.0.0.1) listening probe on known risky/debug/proxy/C2 ports.
 * 4) Best-effort /proc/net/tcp|udp socket summary (gracefully handles API 29+ SELinux restriction).
 * 5) DNS query telemetry ring buffer from MiniSwgDnsVpnService (DGA / DNS tunneling / blocked domains).
 * 6) Screened call anomalies & recent blocked threat events.
 */
object NetworkSecurityTelemetryCollector {

    data class ProbedPort(
        val port: Int,
        val serviceLabel: String,
        val riskNote: String,
        val isOpen: Boolean
    )

    data class ProcSocketSummary(
        val restrictedByOs: Boolean,
        val totalSockets: Int,
        val externalEstablishedCount: Int,
        val suspiciousRemotePorts: List<Int>,
        val listeningLocalPorts: List<Int>
    )

    data class NetworkTelemetrySnapshot(
        val collectedAtMillis: Long,
        val transportLabel: String,
        val isValidated: Boolean,
        val isCaptivePortal: Boolean,
        val isVpnActive: Boolean,
        val dnsVpnShieldActive: Boolean,
        val interfaceName: String,
        val dnsServers: List<String>,
        val privateDnsActive: Boolean,
        val privateDnsServer: String,
        val httpProxyHost: String,
        val httpProxyPort: Int,
        val openLoopbackPorts: List<ProbedPort>,
        val probedPortCount: Int,
        val procSockets: ProcSocketSummary,
        val recentDnsCount: Int,
        val blockedDnsCount: Int,
        val suspiciousDnsDomains: List<String>,
        val screenedCallsCount: Int,
        val unverifiedCallsCount: Int,
        val recentHighSeverityEvents: List<String>,
        val localRiskScore: Int,
        val localFindings: List<String>
    )

    private data class RiskyPortSpec(
        val port: Int,
        val label: String,
        val note: String,
        val weight: Int
    )

    private val riskyPorts = listOf(
        RiskyPortSpec(5555, "ADB over TCP", "Depuración remota expuesta", 30),
        RiskyPortSpec(4444, "Reverse Shell / C2", "Puerto clásico Metasploit/shell remota", 40),
        RiskyPortSpec(1337, "Backdoor / C2", "Puerto frecuente de herramientas de intrusión", 25),
        RiskyPortSpec(31337, "Backdoor", "Puerto histórico de acceso no autorizado", 30),
        RiskyPortSpec(6667, "IRC Botnet", "Canal clásico de mando y control", 25),
        RiskyPortSpec(2323, "Telnet / Mirai", "Puerto de botnets IoT/Telnet alterno", 25),
        RiskyPortSpec(23, "Telnet sin cifrar", "Acceso remoto en texto plano", 25),
        RiskyPortSpec(22, "SSH local", "Servidor SSH activo en el dispositivo", 15),
        RiskyPortSpec(8080, "Proxy HTTP local", "Posible proxy/intercepción local", 15),
        RiskyPortSpec(8888, "Proxy MITM", "Puerto común de Charles/Fiddler/MITM", 20),
        RiskyPortSpec(9050, "Tor SOCKS", "Túnel de anonimización local activo", 15),
        RiskyPortSpec(1080, "SOCKS Proxy", "Proxy SOCKS local expuesto", 20)
    )

    private val suspiciousRemotePortSet = setOf(22, 23, 2323, 4444, 5555, 6667, 1337, 31337, 9001, 9050, 1080, 3389)

    suspend fun collect(
        context: Context,
        recentEvents: List<ThreatEvent> = emptyList()
    ): NetworkTelemetrySnapshot = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val linkProps = activeNetwork?.let { cm.getLinkProperties(it) }

        val transportLabel = when {
            caps == null -> "Sin red"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Datos móviles"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Red activa"
        }
        val isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val isCaptivePortal = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true
        val isVpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true || MiniSwgDnsVpnService.isRunning

        val dnsServers = linkProps?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty().distinct()
        val privateDnsActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            linkProps?.isPrivateDnsActive == true
        } else false
        val privateDnsServer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            linkProps?.privateDnsServerName.orEmpty()
        } else ""

        val proxyInfo = linkProps?.httpProxy
        val proxyHost = proxyInfo?.host.orEmpty()
        val proxyPort = proxyInfo?.port ?: -1

        val openPorts = riskyPorts.map { spec ->
            ProbedPort(
                port = spec.port,
                serviceLabel = spec.label,
                riskNote = spec.note,
                isOpen = isLoopbackPortOpen(spec.port, timeoutMs = 35)
            )
        }.filter { it.isOpen }

        val procSummary = readProcNetBestEffort()

        val recentDns = MiniSwgDnsVpnService.snapshotRecentDnsQueries(limit = 40)
        val blockedDnsCount = recentDns.count { it.blocked }
        val suspiciousDnsDomains = recentDns
            .filter { it.blocked || it.riskScore >= 40 }
            .map { q ->
                if (q.blocked) "${q.domain} [bloqueado]" else "${q.domain} [riesgo ${q.riskScore}]"
            }
            .distinct()
            .take(8)

        val recentCalls = runCatching { AutonomousThreatCache.getRecentScreenedCalls(context) }.getOrDefault(emptyList())
        val unverifiedCalls = recentCalls.count {
            it.stirStatus.equals("NOT_AUTHENTICATED", ignoreCase = true) ||
                it.outcome.equals("blocked", ignoreCase = true) ||
                it.outcome.equals("silenced", ignoreCase = true)
        }

        val highEvents = recentEvents
            .filter { it.severity.equals("critical", true) || it.severity.equals("high", true) }
            .take(6)
            .map { "${it.threatType}: ${it.target} (${it.score.toInt()})" }

        val findings = mutableListOf<String>()
        var score = 0

        if (isCaptivePortal) {
            score += 20
            findings += "Portal cautivo detectado: evita iniciar sesión bancaria en esta red."
        }
        if (proxyHost.isNotBlank() && proxyPort > 0) {
            score += 30
            findings += "Proxy HTTP activo ($proxyHost:$proxyPort): posible intercepción MITM."
        }
        if (!isVpnActive && !privateDnsActive && transportLabel == "Wi-Fi") {
            score += 12
            findings += "Wi-Fi sin DNS privado ni escudo VPN DNS local."
        }
        openPorts.forEach { port ->
            val w = riskyPorts.firstOrNull { it.port == port.port }?.weight ?: 15
            score += w
            findings += "Puerto local abierto ${port.port} (${port.serviceLabel}): ${port.riskNote}."
        }
        if (procSummary.suspiciousRemotePorts.isNotEmpty()) {
            score += 25
            findings += "Conexión saliente a puerto sensible: ${procSummary.suspiciousRemotePorts.joinToString(", ")}."
        }
        if (suspiciousDnsDomains.isNotEmpty()) {
            score += (suspiciousDnsDomains.size * 10).coerceAtMost(28)
            findings += "${suspiciousDnsDomains.size} consulta(s) DNS de riesgo o túnel/DGA."
        }
        if (unverifiedCalls > 0) {
            score += (unverifiedCalls * 6).coerceAtMost(18)
            findings += "$unverifiedCalls llamada(s) reciente(s) sin firma STIR/SHAKEN o bloqueada(s)."
        }
        if (highEvents.isNotEmpty()) {
            score += (highEvents.size * 6).coerceAtMost(18)
            findings += "${highEvents.size} evento(s) reciente(s) de severidad alta o crítica."
        }

        // Also validate DNS server sanity (unexpected rogue LAN DNS when not using VPN)
        if (!MiniSwgDnsVpnService.isRunning && dnsServers.isEmpty() && caps != null) {
            score += 8
            findings += "No se reportan servidores DNS explícitos en la interfaz activa."
        }

        // Re-check any DNS queries without risk pre-calculated if needed
        val sanityDnsCount = recentDns.count {
            !it.blocked && SecurityPocTestSites.analyzeDnsQueryRisk(it.domain).riskScore >= 50
        }
        if (sanityDnsCount > 0 && suspiciousDnsDomains.isEmpty()) {
            score += 20
            findings += "$sanityDnsCount dominio(s) DNS con alta entropía detectados."
        }

        NetworkTelemetrySnapshot(
            collectedAtMillis = System.currentTimeMillis(),
            transportLabel = transportLabel,
            isValidated = isValidated,
            isCaptivePortal = isCaptivePortal,
            isVpnActive = isVpnActive,
            dnsVpnShieldActive = MiniSwgDnsVpnService.isRunning,
            interfaceName = linkProps?.interfaceName.orEmpty(),
            dnsServers = dnsServers,
            privateDnsActive = privateDnsActive,
            privateDnsServer = privateDnsServer,
            httpProxyHost = proxyHost,
            httpProxyPort = proxyPort,
            openLoopbackPorts = openPorts,
            probedPortCount = riskyPorts.size,
            procSockets = procSummary,
            recentDnsCount = recentDns.size,
            blockedDnsCount = blockedDnsCount,
            suspiciousDnsDomains = suspiciousDnsDomains,
            screenedCallsCount = recentCalls.size,
            unverifiedCallsCount = unverifiedCalls,
            recentHighSeverityEvents = highEvents,
            localRiskScore = score.coerceIn(0, 100),
            localFindings = findings
        )
    }

    private fun isLoopbackPortOpen(port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readProcNetBestEffort(): ProcSocketSummary {
        val tcpContent = runCatching {
            val f = File("/proc/net/tcp")
            if (f.exists() && f.canRead()) f.readText() else null
        }.getOrNull()
        val tcp6Content = runCatching {
            val f = File("/proc/net/tcp6")
            if (f.exists() && f.canRead()) f.readText() else null
        }.getOrNull()

        if (tcpContent == null && tcp6Content == null) {
            return ProcSocketSummary(
                restrictedByOs = true,
                totalSockets = 0,
                externalEstablishedCount = 0,
                suspiciousRemotePorts = emptyList(),
                listeningLocalPorts = emptyList()
            )
        }
        return parseProcNetEndpoints(listOfNotNull(tcpContent, tcp6Content).joinToString("\n"))
    }

    /**
     * Pure JVM-testable parser for Linux /proc/net/tcp and /proc/net/tcp6 lines.
     */
    fun parseProcNetEndpoints(procContent: String): ProcSocketSummary {
        var total = 0
        var externalEstablished = 0
        val suspiciousRemote = LinkedHashSet<Int>()
        val listeningLocal = LinkedHashSet<Int>()

        procContent.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("sl")) return@forEach
            val cols = line.split(Regex("\\s+"))
            if (cols.size < 4) return@forEach
            val localParts = cols[1].split(":")
            val remoteParts = cols[2].split(":")
            val stateHex = cols[3].uppercase()
            if (localParts.size != 2 || remoteParts.size != 2) return@forEach

            val localPort = localParts[1].toIntOrNull(16) ?: return@forEach
            val remoteAddr = remoteParts[0]
            val remotePort = remoteParts[1].toIntOrNull(16) ?: return@forEach
            total++

            // 0A = TCP_LISTEN, 01 = TCP_ESTABLISHED
            if (stateHex == "0A") {
                if (localPort > 0) listeningLocal.add(localPort)
            } else if (stateHex == "01") {
                val isLoopback = remoteAddr == "0100007F" || remoteAddr.endsWith("00000000000000000000000001000000")
                if (!isLoopback && remotePort > 0) {
                    externalEstablished++
                    if (remotePort in suspiciousRemotePortSet) {
                        suspiciousRemote.add(remotePort)
                    }
                }
            }
        }
        return ProcSocketSummary(
            restrictedByOs = false,
            totalSockets = total,
            externalEstablishedCount = externalEstablished,
            suspiciousRemotePorts = suspiciousRemote.toList(),
            listeningLocalPorts = listeningLocal.toList().take(12)
        )
    }
}
