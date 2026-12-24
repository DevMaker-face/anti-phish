package com.example.data.autonomous

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.ThreatEvent
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Local-only DNS filtering VpnService (device-security core functionality).
 *
 * Key design choices so normal web browsing never breaks:
 * - Uses /24 virtual subnet (10.111.222.1/24) and routes ONLY 10.111.222.2/32 into TUN so all
 *   HTTP/HTTPS/TLS/banking/video traffic bypasses the tunnel completely untouched.
 * - Excludes this app from the VPN AND binds upstream sockets to the active physical network.
 * - Handles DNS queries concurrently (bounded thread pool) with fast failover across:
 *   1) Primary public UDP/53 resolver (Quad9 9.9.9.9 or Cloudflare 1.1.1.1)
 *   2) Active physical network's DHCP/system DNS servers (crucial for emulators, Wi-Fi & carriers)
 *   3) Secondary public UDP/53 resolvers
 *   4) DNS-over-HTTPS (RFC 8484) directly by IP over port 443 when outbound UDP/53 is blocked
 * - Immediately responds with TCP RST/ACK to TCP packets targeting 10.111.222.2 (e.g., Android
 *   Private DNS probes on port 853 or DNS-over-TCP on port 53) so the OS falls back instantly.
 */
class MiniSwgDnsVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var workerThread: Thread? = null
    private var queryExecutor: ExecutorService? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val running = AtomicBoolean(false)
    private val outputLock = Any()

    private val underlyingNetworkRef = AtomicReference<Network?>(null)
    private val systemDnsServers = CopyOnWriteArrayList<String>()

    // Caches the last fast upstream ("udp:IP" or "doh:IP") to avoid repeated timeouts per query
    @Volatile
    private var lastWorkingUpstream: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AutonomousThreatCache.setDnsVpnDesired(this, false)
            stopVpn()
            return START_NOT_STICKY
        }
        // Covers ACTION_START, null restart intents, and "android.net.VpnService" from Always-On VPN
        AutonomousThreatCache.setDnsVpnDesired(this, true)
        startForegroundNotification()
        startVpn()
        return START_STICKY
    }

    private fun startForegroundNotification() {
        ensureVpnChannel(this)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            901,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, VPN_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.dns_vpn_notif_title))
            .setContentText(getString(R.string.dns_vpn_notif_desc))
            .setOngoing(true)
            .setAutoCancel(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                VPN_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(VPN_NOTIF_ID, notification)
        }
    }

    private fun registerUnderlyingNetworkMonitor() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        refreshPhysicalNetwork(cm)

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                updatePhysicalNetwork(cm, network)
            }

            override fun onLost(network: Network) {
                if (underlyingNetworkRef.get() == network) {
                    refreshPhysicalNetwork(cm)
                    lastWorkingUpstream = null
                }
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: android.net.LinkProperties
            ) {
                if (underlyingNetworkRef.get() == network) {
                    cacheSystemDns(linkProperties)
                }
            }
        }
        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        }.onFailure {
            Log.w(TAG, "Could not register network callback: ${it.message}")
        }
    }

    private fun unregisterUnderlyingNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun refreshPhysicalNetwork(cm: ConnectivityManager) {
        val candidate = findBestPhysicalNetwork(cm)
        if (candidate != null) {
            updatePhysicalNetwork(cm, candidate)
        }
    }

    private fun findBestPhysicalNetwork(cm: ConnectivityManager): Network? {
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            ) {
                return active
            }
        }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }

    private fun updatePhysicalNetwork(cm: ConnectivityManager, network: Network) {
        val previous = underlyingNetworkRef.getAndSet(network)
        if (previous != network) {
            lastWorkingUpstream = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                runCatching { setUnderlyingNetworks(arrayOf(network)) }
            }
        }
        cm.getLinkProperties(network)?.let { cacheSystemDns(it) }
    }

    private fun cacheSystemDns(linkProperties: android.net.LinkProperties) {
        val ips = linkProperties.dnsServers
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .filter { it.isNotBlank() && it != VIRTUAL_DNS_IP && it != LOCAL_TUN_IP && !it.startsWith("127.") }
            .distinct()
        systemDnsServers.clear()
        systemDnsServers.addAll(ips)
    }

    private fun startVpn() {
        if (running.getAndSet(true)) return
        isRunning = true

        registerUnderlyingNetworkMonitor()

        val pfd = runCatching {
            Builder()
                .setSession("Mini-SWG Filtro DNS")
                .addAddress(LOCAL_TUN_IP, 24)
                .addDnsServer(VIRTUAL_DNS_IP)
                // Only route DNS queries to 10.111.222.2; all HTTPS/TCP traffic stays native
                .addRoute(VIRTUAL_DNS_IP, 32)
                .setMtu(TUN_MTU)
                .addDisallowedApplication(packageName)
                .setBlocking(true)
                .also { builder ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        builder.setMetered(false)
                    }
                    val activePhys = underlyingNetworkRef.get()
                    if (activePhys != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                        builder.setUnderlyingNetworks(arrayOf(activePhys))
                    }
                }
                .establish()
        }.getOrNull()

        if (pfd == null) {
            Log.e(TAG, "VpnService Builder.establish() returned null")
            unregisterUnderlyingNetworkMonitor()
            running.set(false)
            isRunning = false
            stopSelf()
            return
        }
        vpnInterface = pfd

        val executor = Executors.newFixedThreadPool(MAX_CONCURRENT_QUERIES) { runnable ->
            Thread(runnable, "MiniSwgDnsWorker").apply { isDaemon = true }
        }
        queryExecutor = executor

        workerThread = Thread({
            runDnsLoop(pfd, executor)
        }, "MiniSwgDnsLoop").apply {
            isDaemon = true
            start()
        }
    }

    private fun runDnsLoop(pfd: ParcelFileDescriptor, executor: ExecutorService) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val packetBuf = ByteArray(4096)

        while (running.get()) {
            val length = try {
                input.read(packetBuf)
            } catch (_: Exception) {
                break
            }
            if (length < 20) continue

            val version = (packetBuf[0].toInt() ushr 4) and 0x0F
            if (version != 4) continue
            val ihl = (packetBuf[0].toInt() and 0x0F) * 4
            if (ihl < 20 || length < ihl) continue
            val ipTotalLen = (((packetBuf[2].toInt() and 0xFF) shl 8) or (packetBuf[3].toInt() and 0xFF))
                .coerceAtMost(length)
            if (ipTotalLen < ihl) continue

            val protocol = packetBuf[9].toInt() and 0xFF
            when (protocol) {
                PROTOCOL_TCP -> {
                    // Instantly reject TCP packets to 10.111.222.2 (e.g., Private DNS port 853 or DNS-over-TCP port 53)
                    // so Android falls back to UDP/53 in <1ms instead of hanging for a full TCP connect timeout.
                    val rstPacket = runCatching { buildTcpRstResponse(packetBuf, ihl, ipTotalLen) }.getOrNull()
                    if (rstPacket != null) {
                        writeToTun(output, rstPacket)
                    }
                }
                PROTOCOL_UDP -> {
                    val snapshot = packetBuf.copyOf(ipTotalLen)
                    runCatching {
                        executor.execute {
                            val response = runCatching {
                                handleIpv4UdpDnsPacket(snapshot, ihl, ipTotalLen)
                            }.getOrNull()
                            if (response != null) {
                                writeToTun(output, response)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun writeToTun(output: FileOutputStream, packet: ByteArray) {
        if (!running.get()) return
        synchronized(outputLock) {
            runCatching { output.write(packet) }
        }
    }

    private fun handleIpv4UdpDnsPacket(buf: ByteArray, ihl: Int, packetEnd: Int): ByteArray? {
        if (packetEnd < ihl + 8) return null

        val srcIp = buf.copyOfRange(12, 16)
        val dstIp = buf.copyOfRange(16, 20)
        val srcPort = ((buf[ihl].toInt() and 0xFF) shl 8) or (buf[ihl + 1].toInt() and 0xFF)
        val dstPort = ((buf[ihl + 2].toInt() and 0xFF) shl 8) or (buf[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return null

        val udpLen = ((buf[ihl + 4].toInt() and 0xFF) shl 8) or (buf[ihl + 5].toInt() and 0xFF)
        val dnsOffset = ihl + 8
        val dnsEnd = if (udpLen >= 8) minOf(packetEnd, dnsOffset + (udpLen - 8)) else packetEnd
        if (dnsEnd - dnsOffset < 12) return null

        val dnsQuery = buf.copyOfRange(dnsOffset, dnsEnd)
        val domain = extractDnsQueryDomain(dnsQuery)?.lowercase().orEmpty()
        val settings = AutonomousThreatCache.loadSettings(this)

        // Official canary domain: returning NXDOMAIN tells Firefox & compliant apps to respect this local DNS shield
        if (domain == "use-application-dns.net") {
            return wrapIpv4UdpResponse(
                srcIp = dstIp,
                dstIp = srcIp,
                srcPort = dstPort,
                dstPort = srcPort,
                payload = buildErrorResponse(dnsQuery, rcode = RCODE_NXDOMAIN)
            )
        }

        val isTrusted = domain.isNotBlank() && AutonomousThreatCache.isDomainTrusted(this, domain)

        val blockedSource = if (domain.isNotBlank() && !isTrusted) {
            AutonomousThreatCache.findBlockedDomainSource(this, domain)
        } else null

        val zeroDayReason = if (!isTrusted && blockedSource == null && settings.dnsHeuristicBlocking && domain.isNotBlank()) {
            AutonomousThreatCache.checkZeroDayPhishingDomain(domain)
        } else null

        val dnsResponse: ByteArray = when {
            blockedSource != null -> {
                recordDnsTelemetry(domain, blocked = true, reason = blockedSource)
                recordBlockedDns(domain, blockedSource)
                buildErrorResponse(dnsQuery, rcode = RCODE_NXDOMAIN)
            }
            zeroDayReason != null -> {
                recordDnsTelemetry(domain, blocked = true, reason = "Zero-Day: $zeroDayReason")
                recordBlockedDns(domain, "Heurística Zero-Day: $zeroDayReason")
                buildErrorResponse(dnsQuery, rcode = RCODE_NXDOMAIN)
            }
            else -> {
                if (domain.isNotBlank()) {
                    recordDnsTelemetry(domain, blocked = false, reason = "")
                }
                val resolved = resolveUpstreamWithFallback(dnsQuery, settings.useQuad9Dns)
                val safePayload = resolved ?: buildErrorResponse(dnsQuery, rcode = RCODE_SERVFAIL)
                if (safePayload.size > MAX_DNS_UDP_PAYLOAD) {
                    buildTruncatedResponse(dnsQuery)
                } else {
                    safePayload
                }
            }
        }

        return wrapIpv4UdpResponse(
            srcIp = dstIp,
            dstIp = srcIp,
            srcPort = dstPort,
            dstPort = srcPort,
            payload = dnsResponse
        )
    }

    /**
     * Tries the last working upstream first, then fails over cleanly across public UDP/53 resolvers,
     * the physical network's own system DNS servers, and finally DNS-over-HTTPS (port 443).
     */
    private fun resolveUpstreamWithFallback(query: ByteArray, useQuad9: Boolean): ByteArray? {
        val primaryIp = if (useQuad9) "9.9.9.9" else "1.1.1.1"
        val secondaryIp = if (useQuad9) "1.1.1.1" else "9.9.9.9"

        val candidates = LinkedHashSet<String>()
        lastWorkingUpstream?.let { candidates.add(it) }
        candidates.add("udp:$primaryIp")
        // System DNS solves emulators (10.0.2.3), captive portals, and networks blocking external UDP/53
        systemDnsServers.forEach { candidates.add("udp:$it") }
        candidates.add("udp:$secondaryIp")
        candidates.add("udp:8.8.8.8")
        // DoH over HTTPS/443 works even when all outbound UDP/53 is blocked by firewall/carrier
        candidates.add("doh:$primaryIp")
        candidates.add("doh:$secondaryIp")
        candidates.add("doh:8.8.8.8")

        for (candidate in candidates) {
            val result = if (candidate.startsWith("udp:")) {
                forwardDnsUdp(query, candidate.removePrefix("udp:"))
            } else {
                forwardDnsDoH(query, candidate.removePrefix("doh:"))
            }
            if (result != null && result.size >= 12) {
                lastWorkingUpstream = candidate
                return result
            }
        }
        Log.w(TAG, "All DNS upstreams failed for query")
        return null
    }

    private fun forwardDnsUdp(query: ByteArray, upstreamIp: String): ByteArray? {
        val socket = DatagramSocket()
        return try {
            // Best-effort protection + explicit physical network binding avoids loops without dropping queries
            protect(socket)
            val net = underlyingNetworkRef.get()
            if (net != null) {
                runCatching { net.bindSocket(socket) }
            }
            socket.soTimeout = UDP_TIMEOUT_MS
            val address = InetAddress.getByName(upstreamIp)
            socket.send(DatagramPacket(query, query.size, address, 53))
            val recvBuf = ByteArray(2048)
            val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
            socket.receive(recvPacket)
            if (recvPacket.length < 12) null else recvBuf.copyOf(recvPacket.length)
        } catch (_: Exception) {
            null
        } finally {
            socket.close()
        }
    }

    private fun forwardDnsDoH(query: ByteArray, upstreamIp: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://$upstreamIp/dns-query")
            val net = underlyingNetworkRef.get()
            conn = (if (net != null) net.openConnection(url) else url.openConnection()) as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = DOH_TIMEOUT_MS
            conn.readTimeout = DOH_TIMEOUT_MS
            conn.doOutput = true
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/dns-message")
            conn.setRequestProperty("Accept", "application/dns-message")
            conn.setFixedLengthStreamingMode(query.size)
            conn.outputStream.use { it.write(query) }
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size >= 12) bytes else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractDnsQueryDomain(dns: ByteArray): String? {
        if (dns.size < 13) return null
        var pos = 12
        val labels = mutableListOf<String>()
        while (pos < dns.size) {
            val len = dns[pos].toInt() and 0xFF
            if (len == 0) break
            if ((len and 0xC0) != 0) break
            pos++
            if (pos + len > dns.size) return null
            labels.add(String(dns, pos, len, Charsets.US_ASCII))
            pos += len
        }
        return if (labels.isEmpty()) null else labels.joinToString(".")
    }

    /**
     * Finds the exact end offset of the DNS Question section so forged error responses
     * do not leave trailing EDNS0 OPT bytes when ARCOUNT is reset to 0.
     */
    private fun findDnsQuestionEnd(query: ByteArray): Int {
        if (query.size < 12) return query.size
        val qdCount = ((query[4].toInt() and 0xFF) shl 8) or (query[5].toInt() and 0xFF)
        var pos = 12
        for (q in 0 until qdCount) {
            while (pos < query.size) {
                val len = query[pos].toInt() and 0xFF
                if (len == 0) {
                    pos++
                    break
                }
                if ((len and 0xC0) == 0xC0) {
                    pos += 2
                    break
                }
                pos += 1 + len
            }
            pos += 4 // QTYPE (2) + QCLASS (2)
            if (pos > query.size) return query.size
        }
        return pos.coerceAtMost(query.size)
    }

    private fun buildErrorResponse(query: ByteArray, rcode: Int): ByteArray {
        val questionEnd = findDnsQuestionEnd(query)
        val resp = query.copyOf(questionEnd)
        val rd = query[2].toInt() and 0x01
        resp[2] = (0x80 or rd).toByte() // QR=1, RD preserved
        resp[3] = (0x80 or (rcode and 0x0F)).toByte() // RA=1, RCODE
        resp[6] = 0; resp[7] = 0 // ANCOUNT=0
        resp[8] = 0; resp[9] = 0 // NSCOUNT=0
        resp[10] = 0; resp[11] = 0 // ARCOUNT=0
        return resp
    }

    private fun buildTruncatedResponse(query: ByteArray): ByteArray {
        val resp = buildErrorResponse(query, rcode = 0)
        resp[2] = (resp[2].toInt() or 0x02).toByte() // TC=1
        return resp
    }

    /**
     * Builds a 40-byte IPv4 TCP RST (or RST+ACK) packet to immediately reject TCP connections
     * to the virtual DNS IP (e.g., Private DNS port 853 or DNS-over-TCP port 53).
     */
    private fun buildTcpRstResponse(buf: ByteArray, ihl: Int, packetEnd: Int): ByteArray? {
        if (packetEnd < ihl + 20) return null
        val inFlags = buf[ihl + 13].toInt() and 0xFF
        if ((inFlags and 0x04) != 0) return null // Never send RST in response to RST

        val srcIp = buf.copyOfRange(12, 16)
        val dstIp = buf.copyOfRange(16, 20)
        val srcPort = ((buf[ihl].toInt() and 0xFF) shl 8) or (buf[ihl + 1].toInt() and 0xFF)
        val dstPort = ((buf[ihl + 2].toInt() and 0xFF) shl 8) or (buf[ihl + 3].toInt() and 0xFF)
        val inSeq = readUInt32(buf, ihl + 4)
        val inAck = readUInt32(buf, ihl + 8)
        val inDataOffset = ((buf[ihl + 12].toInt() ushr 4) and 0x0F) * 4
        val tcpPayloadLen = (packetEnd - (ihl + inDataOffset)).coerceAtLeast(0)

        val hasAck = (inFlags and 0x10) != 0
        val hasSynOrFin = (inFlags and 0x03) != 0
        val outSeq: Long
        val outAck: Long
        val outFlags: Int
        if (hasAck) {
            outSeq = inAck
            outAck = 0L
            outFlags = 0x04 // RST
        } else {
            outSeq = 0L
            val inc = tcpPayloadLen + (if (hasSynOrFin) 1 else 0)
            outAck = (inSeq + inc.coerceAtLeast(1)) and 0xFFFFFFFFL
            outFlags = 0x14 // RST | ACK
        }

        val out = ByteArray(40)
        val bb = ByteBuffer.wrap(out)

        // IPv4 header (20 bytes)
        bb.put(0x45.toByte())
        bb.put(0x00.toByte())
        bb.putShort(40.toShort())
        bb.putShort(0.toShort())
        bb.putShort(0x4000.toShort())
        bb.put(64.toByte())
        bb.put(PROTOCOL_TCP.toByte())
        bb.putShort(0.toShort())
        bb.put(dstIp) // swap
        bb.put(srcIp)

        // TCP header (20 bytes)
        bb.putShort(dstPort.toShort()) // swap
        bb.putShort(srcPort.toShort())
        bb.putInt(outSeq.toInt())
        bb.putInt(outAck.toInt())
        bb.put(0x50.toByte()) // data offset = 5 (20 bytes)
        bb.put(outFlags.toByte())
        bb.putShort(0.toShort()) // window
        bb.putShort(0.toShort()) // checksum placeholder
        bb.putShort(0.toShort()) // urgent pointer

        val ipChecksum = calculateChecksum(out, 0, 20)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        val tcpChecksum = calculateTcpChecksum(out, 12, 16, 20, 20)
        out[36] = ((tcpChecksum ushr 8) and 0xFF).toByte()
        out[37] = (tcpChecksum and 0xFF).toByte()
        return out
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)
    }

    private fun calculateTcpChecksum(
        packet: ByteArray,
        srcIpOffset: Int,
        dstIpOffset: Int,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0
        // Pseudo-header: srcIp (4) + dstIp (4) + zero/proto (2) + tcpLen (2)
        sum += ((packet[srcIpOffset].toInt() and 0xFF) shl 8) or (packet[srcIpOffset + 1].toInt() and 0xFF)
        sum += ((packet[srcIpOffset + 2].toInt() and 0xFF) shl 8) or (packet[srcIpOffset + 3].toInt() and 0xFF)
        sum += ((packet[dstIpOffset].toInt() and 0xFF) shl 8) or (packet[dstIpOffset + 1].toInt() and 0xFF)
        sum += ((packet[dstIpOffset + 2].toInt() and 0xFF) shl 8) or (packet[dstIpOffset + 3].toInt() and 0xFF)
        sum += PROTOCOL_TCP
        sum += tcpLen
        var i = tcpOffset
        while (i < tcpOffset + tcpLen) {
            if (i + 1 < tcpOffset + tcpLen) {
                sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            } else {
                sum += (packet[i].toInt() and 0xFF) shl 8
            }
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun wrapIpv4UdpResponse(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val totalLen = 20 + 8 + payload.size
        val out = ByteArray(totalLen)
        val bb = ByteBuffer.wrap(out)

        // IPv4 header (20 bytes)
        bb.put(0x45.toByte())
        bb.put(0x00.toByte())
        bb.putShort(totalLen.toShort())
        bb.putShort(0.toShort())
        bb.putShort(0x4000.toShort())
        bb.put(64.toByte())
        bb.put(PROTOCOL_UDP.toByte())
        bb.putShort(0.toShort())
        bb.put(srcIp)
        bb.put(dstIp)

        // UDP header (8 bytes)
        bb.putShort(srcPort.toShort())
        bb.putShort(dstPort.toShort())
        bb.putShort((8 + payload.size).toShort())
        bb.putShort(0.toShort()) // UDP checksum optional in IPv4 (RFC 768)

        bb.put(payload)

        val ipChecksum = calculateChecksum(out, 0, 20)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()
        return out
    }

    private fun calculateChecksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + len) {
            if (i + 1 < offset + len) {
                sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            } else {
                sum += (buf[i].toInt() and 0xFF) shl 8
            }
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun recordBlockedDns(domain: String, source: String) {
        AutonomousThreatCache.incrementDnsBlocked(this)
        val dedupHash = "dns|$domain"
        if (!AutonomousThreatCache.markHashIfNew(this, dedupHash)) return
        AutonomousThreatCache.enqueueEvent(
            this,
            ThreatEvent(
                id = UUID.randomUUID().toString(),
                timestampMillis = System.currentTimeMillis(),
                target = domain,
                threatType = "dns_sinkhole_block",
                severity = "critical",
                action = "blocked",
                score = 96.0,
                source = "Escudo DNS",
                reason = "Bloqueado antes de conectar ($source)"
            )
        )
        ThreatNotificationHelper.notifyThreat(
            context = this,
            title = "Dominio malicioso bloqueado (DNS)",
            body = "Se impidió la conexión a $domain ($source).",
            uniqueKey = domain.hashCode()
        )
    }

    private fun stopVpn() {
        running.set(false)
        isRunning = false
        unregisterUnderlyingNetworkMonitor()
        runCatching { queryExecutor?.shutdownNow() }
        queryExecutor = null
        synchronized(outputLock) {
            runCatching { vpnInterface?.close() }
            vpnInterface = null
        }
        workerThread?.interrupt()
        workerThread = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (AutonomousThreatCache.isDnsVpnDesired(this)) {
            Log.i(TAG, "Task removed from recents; re-asserting DNS VPN foreground service survival")
            scheduleWatchdogResurrection(this, delayMs = 1500L)
            runCatching {
                val restartIntent = Intent(applicationContext, MiniSwgDnsVpnService::class.java).apply {
                    action = ACTION_START
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(applicationContext, restartIntent)
                } else {
                    startService(restartIntent)
                }
            }
        }
    }

    override fun onDestroy() {
        val wasDesired = AutonomousThreatCache.isDnsVpnDesired(this)
        stopVpn()
        if (wasDesired) {
            Log.w(TAG, "MiniSwgDnsVpnService destroyed unexpectedly while still desired; scheduling immediate revival")
            scheduleWatchdogResurrection(this, delayMs = 1000L)
        }
        super.onDestroy()
    }

    override fun onRevoke() {
        AutonomousThreatCache.setDnsVpnDesired(this, false)
        stopVpn()
        super.onRevoke()
    }

    companion object {
        private const val TAG = "MiniSwgDnsVpn"

        const val ACTION_START = "com.example.miniswg.DNS_VPN_START"
        const val ACTION_STOP = "com.example.miniswg.DNS_VPN_STOP"

        fun scheduleWatchdogResurrection(context: Context, delayMs: Long = 1000L) {
            runCatching {
                val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
                val healIntent = Intent(context.applicationContext, MiniSwgBootReceiver::class.java).apply {
                    action = MiniSwgBootReceiver.ACTION_WATCHDOG_HEAL
                }
                val pi = PendingIntent.getBroadcast(
                    context.applicationContext,
                    8802,
                    healIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val triggerAt = SystemClock.elapsedRealtime() + delayMs
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                }
            }
        }

        private const val LOCAL_TUN_IP = "10.111.222.1"
        private const val VIRTUAL_DNS_IP = "10.111.222.2"
        private const val TUN_MTU = 1500
        private const val MAX_DNS_UDP_PAYLOAD = TUN_MTU - 28

        private const val PROTOCOL_TCP = 6
        private const val PROTOCOL_UDP = 17
        private const val RCODE_SERVFAIL = 2
        private const val RCODE_NXDOMAIN = 3

        private const val MAX_CONCURRENT_QUERIES = 16
        private const val UDP_TIMEOUT_MS = 1200
        private const val DOH_TIMEOUT_MS = 2200

        private const val VPN_CHANNEL_ID = "miniswg_dns_vpn_channel"
        private const val VPN_NOTIF_ID = 9020

        @Volatile
        var isRunning: Boolean = false
            private set

        private const val MAX_TELEMETRY_ENTRIES = 64
        private val dnsTelemetryRing = java.util.concurrent.ConcurrentLinkedDeque<DnsQueryTelemetry>()

        data class DnsQueryTelemetry(
            val domain: String,
            val blocked: Boolean,
            val reason: String,
            val riskScore: Int,
            val entropy: Double,
            val timestampMillis: Long
        )

        fun recordDnsTelemetry(domain: String, blocked: Boolean, reason: String) {
            if (domain.isBlank()) return
            val risk = com.example.data.engine.SecurityPocTestSites.analyzeDnsQueryRisk(domain)
            dnsTelemetryRing.addFirst(
                DnsQueryTelemetry(
                    domain = domain.take(120),
                    blocked = blocked,
                    reason = reason.take(120),
                    riskScore = risk.riskScore,
                    entropy = risk.entropy,
                    timestampMillis = System.currentTimeMillis()
                )
            )
            while (dnsTelemetryRing.size > MAX_TELEMETRY_ENTRIES) {
                dnsTelemetryRing.pollLast()
            }
        }

        fun snapshotRecentDnsQueries(limit: Int = 30): List<DnsQueryTelemetry> {
            return dnsTelemetryRing.take(limit)
        }

        private fun ensureVpnChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                if (manager.getNotificationChannel(VPN_CHANNEL_ID) != null) return
                val channel = NotificationChannel(
                    VPN_CHANNEL_ID,
                    context.getString(R.string.dns_vpn_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.dns_vpn_notif_desc)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}
