package com.example

import com.example.data.autonomous.OtaReleaseInfo
import com.example.data.autonomous.OtaSourceType
import com.example.data.autonomous.OtaUpdateManager
import com.example.data.autonomous.OtaVersionComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaVersionComparatorTest {

    @Test
    fun buildConfigMatchesVersionProperties() {
        assertTrue(BuildConfig.VERSION_CODE >= 3)
        assertEquals("1.2.1", BuildConfig.VERSION_NAME)
    }

    @Test
    fun semVerAndVersionCodeComparisonWorksAccurately() {
        assertTrue(OtaVersionComparator.isRemoteNewer(3, "1.2.1", 2, "1.2.0"))
        assertTrue(OtaVersionComparator.isRemoteNewer(2, "1.2.1", 2, "1.2.0"))
        assertTrue(OtaVersionComparator.isRemoteNewer(0, "v1.3.0", 2, "1.2.0"))
        assertTrue(OtaVersionComparator.compareSemVer("1.2.0", "1.2.0-rc1") > 0)

        assertFalse(OtaVersionComparator.isRemoteNewer(2, "1.2.0", 2, "1.2.0"))
        assertFalse(OtaVersionComparator.isRemoteNewer(1, "1.1.0", 2, "1.2.0"))
        assertFalse(OtaVersionComparator.isRemoteNewer(0, "1.2.0-beta", 2, "1.2.0"))
    }

    @Test
    fun picksNewestReleaseBetweenGitHubAndGoogleDrive() {
        val github = OtaReleaseInfo(
            source = OtaSourceType.GITHUB,
            versionCode = 3,
            versionName = "1.2.1",
            downloadUrl = "https://github.com/inse-eirl/mini-swg/releases/download/v1.2.1/app.apk"
        )
        val drive = OtaReleaseInfo(
            source = OtaSourceType.GOOGLE_DRIVE,
            versionCode = 4,
            versionName = "1.3.0",
            downloadUrl = "https://drive.usercontent.google.com/download?id=1AbCdEfGhIjKlMnOpQrStUvWxYz&export=download"
        )

        val chosen = OtaVersionComparator.pickNewestUpdate(listOf(github, drive), 2, "1.2.0")
        assertNotNull(chosen)
        assertEquals(OtaSourceType.GOOGLE_DRIVE, chosen?.source)
        assertEquals(4, chosen?.versionCode)

        val noneNewer = OtaVersionComparator.pickNewestUpdate(listOf(github, drive), 5, "1.4.0")
        assertNull(noneNewer)
    }

    @Test
    fun normalizesGitHubRepoSlugsAndDriveUrls() {
        assertEquals("inse-eirl/mini-swg", OtaUpdateManager.normalizeGitHubRepoSlug("inse-eirl/mini-swg"))
        assertEquals("inse-eirl/mini-swg", OtaUpdateManager.normalizeGitHubRepoSlug("https://github.com/inse-eirl/mini-swg.git"))
        assertEquals("inse-eirl/mini-swg", OtaUpdateManager.normalizeGitHubRepoSlug("https://api.github.com/repos/inse-eirl/mini-swg/releases/latest"))
        assertNull(OtaUpdateManager.normalizeGitHubRepoSlug("invalid"))

        val sampleId = "1AbCdEfGhIjKlMnOpQrStUvWxYz0123"
        val expectedDrive = "https://drive.usercontent.google.com/download?id=$sampleId&export=download"
        assertEquals(expectedDrive, OtaUpdateManager.normalizeDriveDownloadUrl(sampleId))
        assertEquals(
            expectedDrive,
            OtaUpdateManager.normalizeDriveDownloadUrl("https://drive.google.com/file/d/$sampleId/view?usp=sharing")
        )
        assertEquals(
            expectedDrive,
            OtaUpdateManager.normalizeDriveDownloadUrl("https://drive.google.com/open?id=$sampleId")
        )
    }

    @Test
    fun parsesGitHubReleaseAndDriveManifestJson() {
        val ghReleaseJson = """
            {
              "tag_name": "v1.3.0",
              "name": "Mini-SWG v1.3.0",
              "body": "Mejoras de protección OTA (versionCode: 4)",
              "html_url": "https://github.com/inse-eirl/mini-swg/releases/tag/v1.3.0",
              "published_at": "2026-12-23T10:00:00Z",
              "assets": [
                {
                  "name": "ota-manifest.json",
                  "browser_download_url": "https://github.com/inse-eirl/mini-swg/releases/download/v1.3.0/ota-manifest.json",
                  "size": 250
                },
                {
                  "name": "Mini-SWG-v1.3.0.apk",
                  "browser_download_url": "https://github.com/inse-eirl/mini-swg/releases/download/v1.3.0/Mini-SWG-v1.3.0.apk",
                  "size": 12000000
                }
              ]
            }
        """.trimIndent()
        val ghManifestJson = """
            {
              "versionCode": 4,
              "versionName": "1.3.0",
              "changelog": "Soporte OTA completo",
              "sha256": "abc123"
            }
        """.trimIndent()

        val ghParsed = OtaUpdateManager.parseGitHubReleaseJson(ghReleaseJson, ghManifestJson)
        assertNotNull(ghParsed)
        assertEquals(4, ghParsed?.versionCode)
        assertEquals("1.3.0", ghParsed?.versionName)
        assertEquals("abc123", ghParsed?.sha256)
        assertTrue(ghParsed?.downloadUrl?.endsWith(".apk") == true)

        val driveManifestJson = """
            {
              "versionCode": 5,
              "versionName": "1.4.0",
              "apkUrl": "https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123/view?usp=sharing",
              "changelog": "Nueva compilación en Drive"
            }
        """.trimIndent()
        val driveParsed = OtaUpdateManager.parseDriveManifestJson(
            driveManifestJson,
            "https://drive.usercontent.google.com/download?id=manifestId&export=download"
        )
        assertNotNull(driveParsed)
        assertEquals(OtaSourceType.GOOGLE_DRIVE, driveParsed?.source)
        assertEquals(5, driveParsed?.versionCode)
        assertEquals("1.4.0", driveParsed?.versionName)
        assertTrue(driveParsed?.downloadUrl?.contains("drive.usercontent.google.com/download?id=1AbCdEfGhIjKlMnOpQrStUvWxYz0123") == true)
    }
}
