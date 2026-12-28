package com.hongguo.android

import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class UpdateSourcesTest {
    private val apk = "https://github.com/OOIUa/hongguo-android/releases/download/v0.4.0/hongguo-android-0.4.0.apk"
    private val manifest = "https://github.com/OOIUa/hongguo-android/releases/latest/download/update.json"

    @Test fun canonicalGithubReleaseUrlsAreTheOnlyUpdateChannel() {
        assertEquals(apk, UpdateSources.canonical(apk))
        assertEquals(manifest, UpdateSources.canonical(manifest))
        for (url in listOf(apk, manifest)) {
            assertEquals(url, UpdateSources.checkedTransportUri(url).toString())
        }
    }

    @Test fun signedGithubAssetRedirectTargetsAreAccepted() {
        for (url in listOf(
            "https://release-assets.githubusercontent.com/asset/file?sig=public-test",
            "https://objects.githubusercontent.com/asset?download=1",
        )) {
            assertEquals(url, UpdateSources.checkedTransportUri(url).toString())
        }
    }

    @Test fun legacyMirrorAndWrappedUrlsAreRejected() {
        for (url in listOf(
            "https://gh-proxy.com/$apk",
            "https://ghfast.top/$manifest",
            "https://gh-proxy.com/https://release-assets.githubusercontent.com/github-production-release-asset/1/2/update.json?sp=r&sig=public-test",
            "https://ghfast.top/https://objects.githubusercontent.com/github-production-release-asset/3/4/update.json?sp=r&sig=public-test",
            "https://gh-proxy.com/https://evil.example/file.apk",
            "https://ghfast.top/https://127.0.0.1/update.json",
            "https://gh-proxy.com.attacker.example/$apk",
            "https://user:fixture@gh-proxy.com/$apk",
            "https://gh-proxy.com:444/$apk",
            "https://gh-proxy.com/",
            "https://raw.githubusercontent.com/O/R/main/update.json",
            "http://release-assets.githubusercontent.com/a",
        )) {
            reject { UpdateSources.canonical(url) }
            reject { UpdateSources.checkedTransportUri(url) }
        }
    }

    @Test fun wrappingRejectsAnythingOtherThanPublicReleaseResource() {
        for (url in listOf("http://github.com/O/R/releases/latest/download/update.json", "https://example.com/a",
            "https://github.com/O/R/blob/main/update.json", "https://github.com/O/R/releases/download/v1/../a.apk",
            "https://github.com/O/R/releases/download/v1/a%2fb.apk", "$apk?secret=fixture", "$apk#part")) {
            reject { UpdateSources.canonical(url) }
            reject { UpdateSources.checkedTransportUri(url) }
        }
    }

    @Test fun redirectsStayOnGithubOrSignedAssetHosts() {
        val initial = URI(manifest)
        val tagged = "https://github.com/OOIUa/hongguo-android/releases/download/v0.4.0/update.json"
        assertEquals(tagged, UpdateSources.resolveRedirect(initial, tagged).toString())
        assertEquals(tagged, UpdateSources.resolveRedirect(initial,
            "/OOIUa/hongguo-android/releases/download/v0.4.0/update.json").toString())
        val asset = "https://release-assets.githubusercontent.com/release-asset/update.json?signature=public-test"
        assertEquals(asset, UpdateSources.resolveRedirect(initial, asset).toString())
        reject { UpdateSources.resolveRedirect(initial, "//attacker.example/file.apk") }
        reject { UpdateSources.resolveRedirect(initial, "/https://attacker.example/file.apk") }
        reject { UpdateSources.resolveRedirect(initial, "https://gh-proxy.com/$manifest") }
    }

    private fun reject(action: () -> Unit) {
        try { action(); fail("Unsafe update route accepted") }
        catch (expected: IllegalArgumentException) { assertEquals("UPDATE_SOURCE_URL_INVALID", expected.message) }
    }
}
