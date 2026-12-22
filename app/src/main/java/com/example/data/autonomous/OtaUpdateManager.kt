package com.example.data.autonomous

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

enum class OtaSourceType(val displayName: String) {
    GITHUB("GitHub"),
    GOOGLE_DRIVE("Google Drive")
}

data class OtaReleaseInfo(
    val source: OtaSourceType,
    val versionCode: Int,
    val versionName: String,
    val changelog: String = "",
    val downloadUrl: String = "",
    val releasePageUrl: String = "",
    val sha256: String = "",
    val publishedAt: String = "",
    val fileSizeBytes: Long = 0L
) {
    val uniqueVersionKey: String
        get() = "${versionCode}_${versionName.trim().lowercase()}"

    val formattedVersion: String
        get() {
            val clean = versionName.trim().removePrefix("v").removePrefix("V")
            return when {
                clean.isNotEmpty() && versionCode > 0 -> "v$clean ($versionCode)"
                clean.isNotEmpty() -> "v$clean"
                versionCode > 0 -> "build $versionCode"
                else -> "desconocida"
            }
        }
}

data class OtaCheckResult(
    val currentVersionCode: Int,
    val currentVersionName: String,
    val availableUpdate: OtaReleaseInfo? = null,
    val githubLatest: OtaReleaseInfo? = null,
    val driveLatest: OtaReleaseInfo? = null,
    val checkedGitHub: Boolean = false,
    val checkedDrive: Boolean = false,
    val errorMessage: String? = null,
    val checkedAtMillis: Long = System.currentTimeMillis()
)

data class ParsedSemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String?
)

object OtaVersionComparator {

    private val semVerRegex = Regex("""v?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?""")
    private val versionCodeRegex = Regex(
        """(?i)(?:versionCode|version_code|build|vc)\s*[:=#-]?\s*(\d{1,9})"""
    )

    fun parseSemVer(raw: String): ParsedSemVer {
        val clean = raw.trim().substringBefore('+').trim()
        val match = semVerRegex.find(clean) ?: return ParsedSemVer(0, 0, 0, null)
        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: 0
        val pre = match.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() }
        return ParsedSemVer(major, minor, patch, pre)
    }

    fun compareSemVer(aRaw: String, bRaw: String): Int {
        val a = parseSemVer(aRaw)
        val b = parseSemVer(bRaw)
        if (a.major != b.major) return a.major.compareTo(b.major)
        if (a.minor != b.minor) return a.minor.compareTo(b.minor)
        if (a.patch != b.patch) return a.patch.compareTo(b.patch)

        // Stable release > pre-release (1.2.0 > 1.2.0-rc1)
        return when {
            a.preRelease == null && b.preRelease == null -> 0
            a.preRelease == null -> 1
            b.preRelease == null -> -1
            else -> comparePreRelease(a.preRelease, b.preRelease)
        }
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val aParts = a.split('.')
        val bParts = b.split('.')
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            if (i >= aParts.size) return -1
            if (i >= bParts.size) return 1
            val p1 = aParts[i]
            val p2 = bParts[i]
            val n1 = p1.toIntOrNull()
            val n2 = p2.toIntOrNull()
            val cmp = when {
                n1 != null && n2 != null -> n1.compareTo(n2)
                n1 != null -> -1
                n2 != null -> 1
                else -> p1.compareTo(p2, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun isRemoteNewer(
        remoteVersionCode: Int,
        remoteVersionName: String,
        localVersionCode: Int,
        localVersionName: String
    ): Boolean {
        if (remoteVersionCode > 0 && localVersionCode > 0) {
            if (remoteVersionCode > localVersionCode) return true
            if (remoteVersionCode < localVersionCode) return false
            return compareSemVer(remoteVersionName, localVersionName) > 0
        }
        if (remoteVersionName.isNotBlank() && localVersionName.isNotBlank()) {
            return compareSemVer(remoteVersionName, localVersionName) > 0
        }
        return remoteVersionCode > localVersionCode
    }

    fun compareReleases(a: OtaReleaseInfo, b: OtaReleaseInfo): Int {
        if (a.versionCode > 0 && b.versionCode > 0 && a.versionCode != b.versionCode) {
            return a.versionCode.compareTo(b.versionCode)
        }
        val semCmp = compareSemVer(a.versionName, b.versionName)
        if (semCmp != 0) return semCmp
        return a.versionCode.compareTo(b.versionCode)
    }

    fun pickNewestUpdate(
        candidates: List<OtaReleaseInfo>,
        localVersionCode: Int,
        localVersionName: String
    ): OtaReleaseInfo? {
        return candidates
            .filter {
                isRemoteNewer(
                    remoteVersionCode = it.versionCode,
                    remoteVersionName = it.versionName,
                    localVersionCode = localVersionCode,
                    localVersionName = localVersionName
                )
            }
            .maxWithOrNull { first, second -> compareReleases(first, second) }
    }

    fun extractVersionCodeFromText(text: String): Int {
        if (text.isBlank()) return 0
        return versionCodeRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    fun extractSemVerFromText(text: String): String {
        if (text.isBlank()) return ""
        return semVerRegex.find(text)?.value?.removePrefix("v")?.removePrefix("V").orEmpty()
    }
}

object OtaUpdateManager {

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_JSON_BYTES = 512 * 1024

    private val driveFileDRegex = Regex("""drive\.google\.com/file/d/([A-Za-z0-9_-]{15,})""")
    private val driveIdParamRegex = Regex("""[?&]id=([A-Za-z0-9_-]{15,})""")
    private val bareDriveIdRegex = Regex("""^[A-Za-z0-9_-]{20,}$""")

    fun normalizeGitHubRepoSlug(rawInput: String): String? {
        val raw = rawInput.trim().removeSuffix("/").removeSuffix(".git")
        if (raw.isBlank()) return null

        val apiPrefix = "https://api.github.com/repos/"
        if (raw.startsWith(apiPrefix, ignoreCase = true)) {
            val rest = raw.substring(apiPrefix.length).trim('/')
            val parts = rest.split('/').filter { it.isNotBlank() }
            return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else null
        }

        val webNormalized = raw
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
        val parts = webNormalized.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        if (!owner.matches(Regex("[A-Za-z0-9_.-]+")) || !repo.matches(Regex("[A-Za-z0-9_.-]+"))) {
            return null
        }
        return "$owner/$repo"
    }

    fun extractDriveFileId(rawInput: String): String? {
        val raw = rawInput.trim()
        if (raw.isBlank()) return null
        if (bareDriveIdRegex.matches(raw)) return raw
        driveFileDRegex.find(raw)?.groupValues?.getOrNull(1)?.let { return it }
        if (raw.contains("drive.google.com", ignoreCase = true) ||
            raw.contains("drive.usercontent.google.com", ignoreCase = true)
        ) {
            driveIdParamRegex.find(raw)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    fun normalizeDriveDownloadUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return ""
        val fileId = extractDriveFileId(trimmed)
        if (fileId != null) {
            return "https://drive.usercontent.google.com/download?id=$fileId&export=download"
        }
        return trimmed
    }

    fun parseDriveManifestJson(jsonText: String, sourceUrl: String): OtaReleaseInfo? {
        return runCatching {
            val obj = JSONObject(jsonText)
            val versionCode = obj.optInt("versionCode", obj.optInt("build", 0))
            val rawVerName = obj.optString("versionName")
                .ifBlank { obj.optString("version") }
                .ifBlank { obj.optString("tag") }
                .trim()
                .removePrefix("v")
                .removePrefix("V")
            if (versionCode <= 0 && rawVerName.isBlank()) return@runCatching null

            val rawApk = obj.optString("apkUrl")
                .ifBlank { obj.optString("downloadUrl") }
                .ifBlank { obj.optString("url") }
                .trim()
            val normalizedApk = if (rawApk.isNotBlank()) normalizeDriveDownloadUrl(rawApk) else sourceUrl
            val pageUrl = obj.optString("releasePageUrl")
                .ifBlank { rawApk }
                .ifBlank { sourceUrl }

            OtaReleaseInfo(
                source = OtaSourceType.GOOGLE_DRIVE,
                versionCode = versionCode,
                versionName = rawVerName.ifBlank { versionCode.toString() },
                changelog = obj.optString("changelog").ifBlank { obj.optString("notes") }.trim(),
                downloadUrl = normalizedApk,
                releasePageUrl = pageUrl,
                sha256 = obj.optString("sha256").trim(),
                publishedAt = obj.optString("publishedAt").trim(),
                fileSizeBytes = obj.optLong("fileSizeBytes", 0L)
            )
        }.getOrNull()
    }

    fun parseGitHubReleaseJson(
        releaseJsonText: String,
        manifestAssetJsonText: String? = null
    ): OtaReleaseInfo? {
        return runCatching {
            val rel = JSONObject(releaseJsonText)
            if (rel.optBoolean("draft", false)) return@runCatching null

            val tagName = rel.optString("tag_name").trim()
            val releaseName = rel.optString("name").trim()
            val body = rel.optString("body").trim()
            val htmlUrl = rel.optString("html_url").trim()
            val publishedAt = rel.optString("published_at").trim()

            var apkDownloadUrl = ""
            var apkSize = 0L
            var apkFilename = ""
            val assets = rel.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val assetName = asset.optString("name").trim()
                    val dlUrl = asset.optString("browser_download_url").trim()
                    if (assetName.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank() && apkDownloadUrl.isBlank()) {
                        apkDownloadUrl = dlUrl
                        apkSize = asset.optLong("size", 0L)
                        apkFilename = assetName
                    }
                }
            }

            val manifestObj = manifestAssetJsonText?.let { runCatching { JSONObject(it) }.getOrNull() }
            val manifestVersionCode = manifestObj?.optInt("versionCode", 0) ?: 0
            val manifestVersionName = manifestObj?.optString("versionName")?.trim()
                ?.removePrefix("v")?.removePrefix("V").orEmpty()
            val manifestApkUrl = manifestObj?.optString("apkUrl")?.trim().orEmpty()
            val manifestChangelog = manifestObj?.optString("changelog")?.trim().orEmpty()
            val manifestSha = manifestObj?.optString("sha256")?.trim().orEmpty()

            val versionName = when {
                manifestVersionName.isNotBlank() -> manifestVersionName
                tagName.isNotBlank() -> OtaVersionComparator.extractSemVerFromText(tagName)
                    .ifBlank { tagName.removePrefix("v").removePrefix("V") }
                releaseName.isNotBlank() -> OtaVersionComparator.extractSemVerFromText(releaseName)
                apkFilename.isNotBlank() -> OtaVersionComparator.extractSemVerFromText(apkFilename)
                else -> ""
            }
            val versionCode = when {
                manifestVersionCode > 0 -> manifestVersionCode
                else -> OtaVersionComparator.extractVersionCodeFromText(body)
                    .takeIf { it > 0 }
                    ?: OtaVersionComparator.extractVersionCodeFromText(releaseName)
                        .takeIf { it > 0 }
                    ?: OtaVersionComparator.extractVersionCodeFromText(apkFilename)
            }
            if (versionCode <= 0 && versionName.isBlank()) return@runCatching null

            val finalDownloadUrl = manifestApkUrl
                .ifBlank { apkDownloadUrl }
                .ifBlank { htmlUrl }

            OtaReleaseInfo(
                source = OtaSourceType.GITHUB,
                versionCode = versionCode,
                versionName = versionName,
                changelog = manifestChangelog.ifBlank { body },
                downloadUrl = finalDownloadUrl,
                releasePageUrl = htmlUrl.ifBlank { finalDownloadUrl },
                sha256 = manifestSha,
                publishedAt = publishedAt,
                fileSizeBytes = apkSize
            )
        }.getOrNull()
    }

    fun extractGitHubManifestAssetUrl(releaseJsonText: String): String? {
        return runCatching {
            val rel = JSONObject(releaseJsonText)
            val assets = rel.optJSONArray("assets") ?: return@runCatching null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim().lowercase()
                if (name == "ota-manifest.json" || name == "manifest.json" || name.endsWith("-ota.json")) {
                    return@runCatching asset.optString("browser_download_url").trim().takeIf { it.isNotBlank() }
                }
            }
            null
        }.getOrNull()
    }

    suspend fun checkBothSources(
        githubRepo: String,
        driveUrl: String,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): OtaCheckResult = withContext(Dispatchers.IO) {
        val repoSlug = normalizeGitHubRepoSlug(githubRepo.ifBlank { BuildConfig.DEFAULT_OTA_GITHUB_REPO })
        val effectiveDrive = driveUrl.ifBlank { BuildConfig.DEFAULT_OTA_DRIVE_URL }.trim()

        if (repoSlug == null && effectiveDrive.isBlank()) {
            return@withContext OtaCheckResult(
                currentVersionCode = currentVersionCode,
                currentVersionName = currentVersionName,
                errorMessage = "Configura un repositorio GitHub o un enlace de Google Drive para comprobar actualizaciones."
            )
        }

        val errors = mutableListOf<String>()
        var ghRelease: OtaReleaseInfo? = null
        var driveRelease: OtaReleaseInfo? = null

        coroutineScope {
            val ghDeferred = repoSlug?.let { slug ->
                async {
                    runCatching { fetchGitHubLatest(slug) }
                        .onFailure { errors.add("GitHub: ${it.message ?: "error de red"}") }
                        .getOrNull()
                }
            }
            val driveDeferred = effectiveDrive.takeIf { it.isNotBlank() }?.let { rawDrive ->
                async {
                    runCatching { fetchDriveLatest(rawDrive) }
                        .onFailure { errors.add("Google Drive: ${it.message ?: "error de red"}") }
                        .getOrNull()
                }
            }
            ghRelease = ghDeferred?.await()
            driveRelease = driveDeferred?.await()
        }

        val candidates = listOfNotNull(ghRelease, driveRelease)
        val newest = OtaVersionComparator.pickNewestUpdate(
            candidates = candidates,
            localVersionCode = currentVersionCode,
            localVersionName = currentVersionName
        )

        OtaCheckResult(
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName,
            availableUpdate = newest,
            githubLatest = ghRelease,
            driveLatest = driveRelease,
            checkedGitHub = repoSlug != null,
            checkedDrive = effectiveDrive.isNotBlank(),
            errorMessage = if (candidates.isEmpty() && errors.isNotEmpty()) errors.joinToString(" · ") else null
        )
    }

    private fun fetchGitHubLatest(repoSlug: String): OtaReleaseInfo? {
        val apiUrl = "https://api.github.com/repos/$repoSlug/releases/latest"
        val response = httpGetText(
            urlStr = apiUrl,
            acceptHeader = "application/vnd.github+json"
        ) ?: return null

        val manifestUrl = extractGitHubManifestAssetUrl(response.body)
        val manifestJson = if (manifestUrl != null) {
            runCatching { httpGetText(manifestUrl)?.body }.getOrNull()
        } else {
            null
        }
        return parseGitHubReleaseJson(response.body, manifestJson)
    }

    private fun fetchDriveLatest(rawDriveUrl: String): OtaReleaseInfo? {
        val normalized = normalizeDriveDownloadUrl(rawDriveUrl)
        val response = httpGetText(normalized, acceptHeader = "application/json, text/plain, */*") ?: return null
        val trimmed = response.body.trimStart()

        if (trimmed.startsWith("{")) {
            return parseDriveManifestJson(trimmed, normalized)
        }

        // If user linked a direct APK file in Drive instead of a JSON manifest, inspect Content-Disposition / HTML title
        val filename = response.contentDispositionFilename.orEmpty()
        val combinedMeta = "$filename\n${response.body.take(4096)}"
        val verName = OtaVersionComparator.extractSemVerFromText(combinedMeta)
        val verCode = OtaVersionComparator.extractVersionCodeFromText(combinedMeta)
        if (verCode <= 0 && verName.isBlank()) return null

        return OtaReleaseInfo(
            source = OtaSourceType.GOOGLE_DRIVE,
            versionCode = verCode,
            versionName = verName,
            changelog = "Actualización APK disponible en Google Drive.",
            downloadUrl = normalized,
            releasePageUrl = rawDriveUrl.takeIf { it.startsWith("http", ignoreCase = true) } ?: normalized
        )
    }

    private data class HttpTextResponse(
        val body: String,
        val contentDispositionFilename: String?
    )

    private fun httpGetText(urlStr: String, acceptHeader: String = "application/json"): HttpTextResponse? {
        val conn = (URL(urlStr).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", acceptHeader)
            conn.setRequestProperty(
                "User-Agent",
                "Mini-SWG/${BuildConfig.VERSION_NAME} (INSE EIRL; Android)"
            )

            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }

            val disp = conn.getHeaderField("Content-Disposition")
            val filename = disp?.let {
                Regex("""filename\*?=(?:UTF-8'')?"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
                    .find(it)?.groupValues?.getOrNull(1)
            }
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.contains("android.package-archive") ||
                contentType.contains("octet-stream")
            ) {
                return HttpTextResponse(body = "", contentDispositionFilename = filename)
            }

            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            var total = 0
            conn.inputStream.use { input ->
                while (total < MAX_JSON_BYTES) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    val toWrite = minOf(read, MAX_JSON_BYTES - total)
                    buffer.write(chunk, 0, toWrite)
                    total += toWrite
                }
            }
            HttpTextResponse(
                body = buffer.toString(Charsets.UTF_8.name()),
                contentDispositionFilename = filename
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Google Play compliant OTA handoff:
     * Uses Android's DownloadManager (zero storage permissions, zero REQUEST_INSTALL_PACKAGES)
     * for direct APK/Drive URLs, or falls back to ACTION_VIEW in browser/Drive app.
     */
    fun startDownloadOrOpen(context: Context, release: OtaReleaseInfo): Boolean {
        val targetUrl = release.downloadUrl.ifBlank { release.releasePageUrl }.trim()
        if (targetUrl.isBlank()) return false

        val looksDirectDownload = targetUrl.endsWith(".apk", ignoreCase = true) ||
            targetUrl.contains("drive.usercontent.google.com", ignoreCase = true) ||
            targetUrl.contains("export=download", ignoreCase = true) ||
            targetUrl.contains("/releases/download/", ignoreCase = true)

        if (looksDirectDownload) {
            val enqueued = runCatching {
                val dm = context.getSystemService(DownloadManager::class.java) ?: return@runCatching false
                val safeVer = release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { release.versionCode.toString() }
                val fileName = "Mini-SWG-v$safeVer.apk"
                val req = DownloadManager.Request(Uri.parse(targetUrl)).apply {
                    setTitle("Mini-SWG $safeVer (${release.source.displayName})")
                    setDescription("Descargando actualización de seguridad…")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setAllowedOverMetered(true)
                    setAllowedOverRoaming(false)
                    setMimeType("application/vnd.android.package-archive")
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }
                dm.enqueue(req)
                true
            }.getOrDefault(false)
            if (enqueued) return true
        }

        return openReleasePage(context, release)
    }

    fun openReleasePage(context: Context, release: OtaReleaseInfo): Boolean {
        val target = release.releasePageUrl.ifBlank { release.downloadUrl }.trim()
        if (target.isBlank()) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
