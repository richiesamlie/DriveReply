package com.drivereply.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateControllerTagTest {

    @Test
    fun formatInstalledGitHubStyleTag_alignsStandardAndPreReleaseTags() {
        assertEquals("v2.0.54", AppUpdateController.formatInstalledGitHubStyleTag("2.0.54", 54L))
        assertEquals("v2.0.54-rc1", AppUpdateController.formatInstalledGitHubStyleTag("2.0.54-rc1", 54L))
        assertEquals("v2.0.54-rc.1", AppUpdateController.formatInstalledGitHubStyleTag("2.0.54-rc.1", 54L))
        assertEquals("v2.0.54", AppUpdateController.formatInstalledGitHubStyleTag("v2.0.54", 54L))
        assertEquals("v2.0.54", AppUpdateController.formatInstalledGitHubStyleTag(" V2.0.54 ", 54L))
    }

    @Test
    fun formatInstalledGitHubStyleTag_handlesLegacyTwoSegmentAndBlankVersionNames() {
        assertEquals("v1.0.1", AppUpdateController.formatInstalledGitHubStyleTag("1.0", 1L))
        assertEquals("v0.0.54", AppUpdateController.formatInstalledGitHubStyleTag(null, 54L))
        assertEquals("v0.0.54", AppUpdateController.formatInstalledGitHubStyleTag("   ", 54L))
    }

    @Test
    fun installedTag_comparesCleanlyWithGitHubReleaseTags() {
        val installedStable = AppUpdateController.formatInstalledGitHubStyleTag("2.0.54", 54L)
        assertEquals(0, GitHubReleaseChecker.compareVersionTags("v2.0.54", installedStable))

        val installedRc = AppUpdateController.formatInstalledGitHubStyleTag("2.0.54-rc1", 54L)
        assertTrue(GitHubReleaseChecker.compareVersionTags("v2.0.54", installedRc) > 0)
        assertEquals(0, GitHubReleaseChecker.compareVersionTags("v2.0.54-rc1", installedRc))
    }
}
