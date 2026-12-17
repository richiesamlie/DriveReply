package com.drivereply.app.util

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GitHubReleaseJsonRobolectricTest {

    @Test
    fun parseReleaseJson_extractsApkAssetNameAndTrustedChecksumsUrlInAnyOrder() {
        val json = """
            {
              "tag_name": "v2.0.52",
              "html_url": "https://github.com/richiesamlie/DriveReply/releases/tag/v2.0.52",
              "assets": [
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.52/SHA256SUMS.txt"
                },
                {
                  "name": "DriveReply-v2.0.52-release.apk",
                  "browser_download_url": "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.52/DriveReply-v2.0.52-release.apk"
                }
              ]
            }
        """.trimIndent()

        val result = GitHubReleaseChecker.parseReleaseJson(json, "v2.0.51")

        assertTrue(result.hasUpdate)
        assertEquals("v2.0.52", result.latestTag)
        assertEquals("DriveReply-v2.0.52-release.apk", result.apkAssetName)
        assertEquals(
            "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.52/DriveReply-v2.0.52-release.apk",
            result.apkDownloadUrl
        )
        assertEquals(
            "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.52/SHA256SUMS.txt",
            result.checksumsDownloadUrl
        )
    }

    @Test
    fun parseReleaseJson_ignoresUntrustedChecksumsUrl() {
        val json = """
            {
              "tag_name": "v2.0.52",
              "html_url": "https://github.com/richiesamlie/DriveReply/releases/tag/v2.0.52",
              "assets": [
                {
                  "name": "DriveReply-v2.0.52-release.apk",
                  "browser_download_url": "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.52/DriveReply-v2.0.52-release.apk"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://attacker.example.com/SHA256SUMS.txt"
                }
              ]
            }
        """.trimIndent()

        val result = GitHubReleaseChecker.parseReleaseJson(json, "v2.0.51")
        assertNull(result.checksumsDownloadUrl)
    }

    @Test
    fun parseReleaseJson_matchingInstalledTagProducesNoFalseUpdatePrompt() {
        val installedStable = AppUpdateController.formatInstalledGitHubStyleTag("2.0.54", 54L)
        val stableJson = """
            {
              "tag_name": "v2.0.54",
              "html_url": "https://github.com/richiesamlie/DriveReply/releases/tag/v2.0.54",
              "assets": []
            }
        """.trimIndent()
        assertFalse(GitHubReleaseChecker.parseReleaseJson(stableJson, installedStable).hasUpdate)

        val installedRc = AppUpdateController.formatInstalledGitHubStyleTag("2.0.54-rc1", 54L)
        val rcJson = """
            {
              "tag_name": "v2.0.54-rc1",
              "html_url": "https://github.com/richiesamlie/DriveReply/releases/tag/v2.0.54-rc1",
              "assets": []
            }
        """.trimIndent()
        assertFalse(GitHubReleaseChecker.parseReleaseJson(rcJson, installedRc).hasUpdate)
        assertTrue(GitHubReleaseChecker.parseReleaseJson(stableJson, installedRc).hasUpdate)
    }
}
