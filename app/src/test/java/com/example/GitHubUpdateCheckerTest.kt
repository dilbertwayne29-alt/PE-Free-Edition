package com.example

import com.example.data.update.GitHubUpdateChecker
import com.example.data.update.UpdateCheckState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GitHubUpdateCheckerTest {

    @Test
    fun testParseGitHubOwnerRepoVariants() {
        assertEquals("dilbertwayne29-alt" to "PE-Free-Edition", GitHubUpdateChecker.parseGitHubOwnerRepo(GitHubUpdateChecker.DEFAULT_GITHUB_REPO))
        assertEquals("alice" to "pe-desk", GitHubUpdateChecker.parseGitHubOwnerRepo("alice/pe-desk"))
        assertEquals("alice" to "pe-desk", GitHubUpdateChecker.parseGitHubOwnerRepo("https://github.com/alice/pe-desk"))
        assertEquals("alice" to "pe-desk", GitHubUpdateChecker.parseGitHubOwnerRepo("https://github.com/alice/pe-desk/releases"))
        assertEquals("alice" to "pe-desk", GitHubUpdateChecker.parseGitHubOwnerRepo("github.com/alice/pe-desk.git/"))
        assertNull(GitHubUpdateChecker.parseGitHubOwnerRepo(""))
        assertNull(GitHubUpdateChecker.parseGitHubOwnerRepo("only-owner"))
    }

    @Test
    fun testCompareSemanticVersions() {
        assertTrue((GitHubUpdateChecker.compareSemanticVersions("1.0", "v1.2.0") ?: 0) < 0)
        assertEquals(0, GitHubUpdateChecker.compareSemanticVersions("1.2", "v1.2.0"))
        assertTrue((GitHubUpdateChecker.compareSemanticVersions("2.0", "1.9.9") ?: 0) > 0)
        assertNull(GitHubUpdateChecker.compareSemanticVersions("1.0", "latest"))
    }

    @Test
    fun testParseAndEvaluateRollingLatestRelease() {
        val downloadUrl = "https://github.com/alice/pe-desk/releases/download/latest/PE-Desk-latest.apk"
        val json = """
            {
              "tag_name": "latest",
              "name": "Latest Build",
              "html_url": "https://github.com/alice/pe-desk/releases/tag/latest",
              "published_at": "2026-12-19T12:00:00Z",
              "body": "Bug fixes and OCR search.",
              "assets": [
                {
                  "name": "PE-Desk-latest.apk",
                  "browser_download_url": "$downloadUrl",
                  "size": 20971520,
                  "updated_at": "2026-12-20T10:00:00Z"
                }
              ]
            }
        """.trimIndent()

        val release = GitHubUpdateChecker.parseReleaseJson("alice/pe-desk", json)
        assertNotNull(release)
        assertEquals("PE-Desk-latest.apk", release!!.apkAssetName)
        assertEquals(downloadUrl, release.apkDownloadUrl)
        assertEquals("20.0 MB", release.formatApkSize())

        val olderInstallMillis = GitHubUpdateChecker.parseIso8601Millis("2026-12-19T00:00:00Z")!!
        val newerInstallMillis = GitHubUpdateChecker.parseIso8601Millis("2026-12-20T12:00:00Z")!!

        val available = GitHubUpdateChecker.evaluateRelease(release, "1.0", olderInstallMillis)
        assertTrue(available is UpdateCheckState.UpdateAvailable)

        val upToDate = GitHubUpdateChecker.evaluateRelease(release, "1.0", newerInstallMillis)
        assertTrue(upToDate is UpdateCheckState.UpToDate)
    }

    @Test
    fun testAllowedGitHubDownloadUrlsAndRepoUrlBuilder() {
        assertTrue(
            GitHubUpdateChecker.isAllowedGitHubDownloadUrl(
                "https://github.com/dilbertwayne29-alt/PE-Free-Edition/releases/download/latest/PE-Desk-latest.apk"
            )
        )
        assertTrue(
            GitHubUpdateChecker.isAllowedGitHubDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-123/app.apk"
            )
        )
        assertTrue(
            GitHubUpdateChecker.isAllowedGitHubDownloadUrl(
                "https://release-assets.githubusercontent.com/asset/app.apk"
            )
        )
        assertTrue(
            !GitHubUpdateChecker.isAllowedGitHubDownloadUrl(
                "http://github.com/alice/repo/releases/download/v1/app.apk"
            )
        )
        assertTrue(
            !GitHubUpdateChecker.isAllowedGitHubDownloadUrl(
                "https://evil.example.com/app.apk"
            )
        )
        assertEquals(
            "https://github.com/dilbertwayne29-alt/PE-Free-Edition",
            GitHubUpdateChecker.buildRepositoryUrl(GitHubUpdateChecker.DEFAULT_GITHUB_REPO)
        )
    }
}
