package com.drivereply.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the pure-JVM pieces of GitHubReleaseChecker.
 *
 * The HTTP / JSON parts of the checker are exercised through the live API
 * by the in-app settings flow; here we cover the deterministic version
 * comparison + legacy-false-positive suppression that gate the
 * "Update available" decision.
 */
class GitHubReleaseCheckerTest {

    // ------------------------------------------------------------------
    //  compareVersionTags
    // ------------------------------------------------------------------

    @Test
    fun compare_equalTags_returnsZero() {
        assertEquals(0, GitHubReleaseChecker.compareVersionTags("v1.0.5", "v1.0.5"))
    }

    @Test
    fun compare_equalTagsDifferentPrefix_returnsZero() {
        assertEquals(0, GitHubReleaseChecker.compareVersionTags("V1.0.5", "v1.0.5"))
    }

    @Test
    fun compare_majorBump() {
        assertTrue(GitHubReleaseChecker.compareVersionTags("v2.0.0", "v1.99.99") > 0)
    }

    @Test
    fun compare_minorBump() {
        assertTrue(GitHubReleaseChecker.compareVersionTags("v1.2.0", "v1.1.99") > 0)
    }

    @Test
    fun compare_patchBump() {
        assertTrue(GitHubReleaseChecker.compareVersionTags("v1.0.10", "v1.0.9") > 0)
    }

    @Test
    fun compare_leftBehind_returnsNegative() {
        assertTrue(GitHubReleaseChecker.compareVersionTags("v1.0.5", "v1.0.6") < 0)
    }

    @Test
    fun compare_shorterRightIsZeroPadded() {
        // 1.0.5 vs 1.0 — treat missing third segment as 0.
        assertTrue(GitHubReleaseChecker.compareVersionTags("v1.0.5", "v1.0") > 0)
    }

    @Test
    fun compare_ignoresPreReleaseSuffix() {
        // "v1.0.6-rc1" is split at '-' so we compare "1.0.6" against "1.0.5".
        assertTrue(GitHubReleaseChecker.compareVersionTags("v1.0.6-rc1", "v1.0.5") > 0)
    }

    @Test
    fun compare_handlesBlankTag() {
        // Empty tag parses to [0]; equal.
        assertEquals(0, GitHubReleaseChecker.compareVersionTags("", ""))
        // Non-empty vs empty: non-empty wins.
        assertTrue(GitHubReleaseChecker.compareVersionTags("v1", "") > 0)
    }

    // ------------------------------------------------------------------
    //  Legacy false-positive suppression
    // ------------------------------------------------------------------

    @Test
    fun legacySuppress_legacyInstalledTag_vsPreRefactorLatest_isSuppressed() {
        // Installed v1.0.1 was the static metadata of all builds <= v1.0.19
        // (per the comment in GitHubReleaseChecker). When the latest release
        // is v1.0.19, we should NOT show "update available" because the
        // user is actually up to date — they just have the legacy tag.
        val installed = "v1.0.1"
        val latest = "v1.0.19"
        // First: tag comparison would say "update available".
        assertTrue(GitHubReleaseChecker.compareVersionTags(latest, installed) > 0)
        // Second: legacy suppress kicks in.
        val suppressed = GitHubReleaseChecker.shouldSuppressLegacyFalsePositive(installed, latest)
        assertTrue(suppressed)
    }

    @Test
    fun legacySuppress_legacyInstalledTag_vsPostRefactorLatest_isNotSuppressed() {
        val installed = "v1.0.1"
        val latest = "v1.0.20" // > LEGACY_STATIC_METADATA_LAST_TAG_PATCH (19)
        assertFalse(
            GitHubReleaseChecker.shouldSuppressLegacyFalsePositive(installed, latest)
        )
    }

    @Test
    fun legacySuppress_doesNotTriggerForNonLegacyInstalls() {
        // A fresh install that already shows v1.0.5 should never be suppressed.
        assertFalse(
            GitHubReleaseChecker.shouldSuppressLegacyFalsePositive("v1.0.5", "v1.0.6")
        )
    }

    // ------------------------------------------------------------------
    //  Signed release asset & URL filtering (S-02 / Q-05)
    // ------------------------------------------------------------------

    @Test
    fun isSignedReleaseApkAsset_acceptsSignedReleaseOnTrustedHttpsHost() {
        assertTrue(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.5/DriveReply-v2.0.5-release.apk"
            )
        )
        assertTrue(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "app-release.apk",
                downloadUrl = "https://objects.githubusercontent.com/github-production-release-asset/123/app-release.apk"
            )
        )
    }

    @Test
    fun isSignedReleaseApkAsset_rejectsUnsignedDebugOrUntrustedAssets() {
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "app-release-unsigned.apk",
                downloadUrl = "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.5/app-release-unsigned.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-debug.apk",
                downloadUrl = "https://github.com/richiesamlie/DriveReply/releases/download/v2.0.5/DriveReply-v2.0.5-debug.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "http://github.com/richiesamlie/DriveReply/releases/download/v2.0.5/DriveReply-v2.0.5-release.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "https://attacker.example.com/DriveReply-v2.0.5-release.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "https://raw.githubusercontent.com/attacker/repo/main/app-release.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "https://github.com/otheruser/DriveReply/releases/download/v2.0.5/app-release.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "https://user@github.com/richiesamlie/DriveReply/releases/download/v2.0.5/app-release.apk"
            )
        )
        assertFalse(
            GitHubReleaseChecker.isSignedReleaseApkAsset(
                name = "DriveReply-v2.0.5-release.apk",
                downloadUrl = "https://github.com:8443/richiesamlie/DriveReply/releases/download/v2.0.5/app-release.apk"
            )
        )
    }

    @Test
    fun compare_stableBeatsPreReleaseWithSameNumericParts() {
        assertTrue(GitHubReleaseChecker.compareVersionTags("v2.0.50", "v2.0.50-rc1") > 0)
        assertTrue(GitHubReleaseChecker.compareVersionTags("v2.0.50-rc1", "v2.0.50") < 0)
        assertEquals(0, GitHubReleaseChecker.compareVersionTags("v2.0.50-beta", "v2.0.50-beta"))
    }

    @Test
    fun parseExpectedSha256_handlesStandardBinaryPrefixAndMalformedLines() {
        val hexA = "A".repeat(64)
        val hexB = "0123456789abcdef".repeat(4)
        val body = """
            # comment line
            not-a-valid-line
            $hexA  ./DriveReply-v2.0.52-release.apk
            $hexB *other-file.apk
        """.trimIndent()

        assertEquals(
            hexA.lowercase(),
            GitHubReleaseChecker.parseExpectedSha256(body, "DriveReply-v2.0.52-release.apk")
        )
        assertEquals(
            hexB,
            GitHubReleaseChecker.parseExpectedSha256(body, "other-file.apk")
        )
        assertEquals(
            null,
            GitHubReleaseChecker.parseExpectedSha256(body, "missing.apk")
        )
    }
}
