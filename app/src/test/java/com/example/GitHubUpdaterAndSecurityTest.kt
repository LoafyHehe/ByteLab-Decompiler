package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.updater.ApkSignatureVerifier
import com.example.core.updater.GitHubUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GitHubUpdaterAndSecurityTest {

    @Test
    fun `semver comparison and release json parsing handle tags, prereleases, and sha256 extraction`() {
        assertTrue(GitHubUpdateManager.compareSemVer("0.0.2", "0.0.1") > 0)
        assertTrue(GitHubUpdateManager.compareSemVer("v0.1.0", "0.0.9") > 0)
        assertEquals(0, GitHubUpdateManager.compareSemVer("v0.0.1", "0.0.1"))
        assertTrue(GitHubUpdateManager.compareSemVer("0.0.2-beta.1", "0.0.2") < 0)
        assertTrue(GitHubUpdateManager.compareSemVer("1.0.0", "0.0.2") > 0)

        assertTrue(GitHubUpdateManager.isTrustedHttpsUrl("https://api.github.com/repos/LoafyHehe/ByteLab-Decompiler/releases/latest"))
        assertTrue(GitHubUpdateManager.isTrustedHttpsUrl("https://objects.githubusercontent.com/some/asset.apk"))
        assertFalse(GitHubUpdateManager.isTrustedHttpsUrl("http://github.com/LoafyHehe/ByteLab-Decompiler/releases"))
        assertFalse(GitHubUpdateManager.isTrustedHttpsUrl("https://evil.example.org/payload.apk"))

        val fakeHash = "a1b2c3d4e5f6".repeat(5) + "0123"
        val sampleJson = """
            {
              "tag_name": "v0.0.2",
              "name": "ByteLab v0.0.2",
              "body": "### What's New\nSHA256: $fakeHash\n",
              "published_at": "2026-05-01T12:00:00Z",
              "html_url": "https://github.com/LoafyHehe/ByteLab-Decompiler/releases/tag/v0.0.2",
              "prerelease": false,
              "assets": [
                {
                  "name": "app-release.apk",
                  "browser_download_url": "https://github.com/LoafyHehe/ByteLab-Decompiler/releases/download/v0.0.2/app-release.apk",
                  "size": 12345678,
                  "content_type": "application/vnd.android.package-archive"
                },
                {
                  "name": "app-release.apk.sha256",
                  "browser_download_url": "https://github.com/LoafyHehe/ByteLab-Decompiler/releases/download/v0.0.2/app-release.apk.sha256",
                  "size": 90,
                  "content_type": "text/plain"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubUpdateManager.parseReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("v0.0.2", parsed!!.tagName)
        assertEquals("0.0.2", parsed.normalizedVersion)
        assertEquals("app-release.apk", parsed.apkAsset?.name)
        assertEquals("app-release.apk.sha256", parsed.checksumAsset?.name)
        assertEquals(fakeHash, parsed.expectedSha256)
    }

    @Test
    fun `apk signature and checksum verifier enforces integrity, package id, downgrade protection, and cert match`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apkFile = File(context.cacheDir, "test_update.apk")
        ZipOutputStream(FileOutputStream(apkFile)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(ByteArray(256) { 0x42 })
            zos.closeEntry()
        }
        val actualSha = ApkSignatureVerifier.computeFileSha256(apkFile)
        val installedCert = "deadbeef".repeat(8)

        // 1. Valid checksum, matching packageId, higher versionCode, matching cert -> PASS
        val validResult = ApkSignatureVerifier.verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = actualSha,
            installedVersionCode = 1L,
            requireChecksum = true,
            overrideInstalledCerts = setOf(installedCert),
            overrideCandidateInfo = Triple(context.packageName, 2L, "0.0.2" to setOf(installedCert))
        )
        assertTrue(validResult.passed)
        assertTrue(validResult.sha256Matched)
        assertTrue(validResult.signatureMatched)

        // 2. Tampered checksum -> FAIL
        val badHash = ApkSignatureVerifier.verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = "f".repeat(64),
            installedVersionCode = 1L,
            requireChecksum = true,
            overrideInstalledCerts = setOf(installedCert),
            overrideCandidateInfo = Triple(context.packageName, 2L, "0.0.2" to setOf(installedCert))
        )
        assertFalse(badHash.passed)
        assertFalse(badHash.sha256Matched)

        // 3. Missing checksum when required -> FAIL
        val missingHash = ApkSignatureVerifier.verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = null,
            installedVersionCode = 1L,
            requireChecksum = true,
            overrideInstalledCerts = setOf(installedCert),
            overrideCandidateInfo = Triple(context.packageName, 2L, "0.0.2" to setOf(installedCert))
        )
        assertFalse(missingHash.passed)

        // 4. Signing cert mismatch -> FAIL
        val wrongCert = ApkSignatureVerifier.verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = actualSha,
            installedVersionCode = 1L,
            requireChecksum = true,
            overrideInstalledCerts = setOf(installedCert),
            overrideCandidateInfo = Triple(context.packageName, 2L, "0.0.2" to setOf("11111111".repeat(8)))
        )
        assertFalse(wrongCert.passed)
        assertFalse(wrongCert.signatureMatched)

        // 5. Version downgrade -> FAIL
        val downgrade = ApkSignatureVerifier.verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = actualSha,
            installedVersionCode = 5L,
            requireChecksum = true,
            overrideInstalledCerts = setOf(installedCert),
            overrideCandidateInfo = Triple(context.packageName, 4L, "0.0.4" to setOf(installedCert))
        )
        assertFalse(downgrade.passed)

        // 6. Wrong package ID -> FAIL
        val wrongPkg = ApkSignatureVerifier.verifyDownloadedApk(
            context = context,
            apkFile = apkFile,
            expectedSha256 = actualSha,
            installedVersionCode = 1L,
            requireChecksum = true,
            overrideInstalledCerts = setOf(installedCert),
            overrideCandidateInfo = Triple("com.imposter.app", 2L, "0.0.2" to setOf(installedCert))
        )
        assertFalse(wrongPkg.passed)

        val expectedMd = MessageDigest.getInstance("SHA-256").digest(apkFile.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(expectedMd, actualSha)
        apkFile.delete()
    }
}
