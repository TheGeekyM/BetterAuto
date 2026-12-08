package com.simoneluconi.betterauto.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {
    @Test
    fun repositoryAsTypedOrLinked() {
        assertEquals("TheGeekyM/BetterAuto", UpdateRules.repo(" TheGeekyM/BetterAuto "))
        assertEquals("TheGeekyM/BetterAuto", UpdateRules.repo("https://github.com/TheGeekyM/BetterAuto.git"))
        assertEquals("owner/my.repo_1", UpdateRules.repo("github.com/owner/my.repo_1/"))
        assertNull(UpdateRules.repo("BetterAuto"))
        assertNull(UpdateRules.repo("owner/repo/releases"))
        assertNull(UpdateRules.repo("owner/.."))
        assertNull(UpdateRules.repo("evil.com/x?y"))
        assertNull(UpdateRules.repo("-owner/repo"))
        assertEquals("https://api.github.com/repos/TheGeekyM/BetterAuto/releases/latest", UpdateRules.latestUrl("TheGeekyM/BetterAuto"))
    }

    @Test
    fun versionsFromNames() {
        assertEquals("0.3.0" to 300, UpdateRules.assetVersion("BetterAuto-0.3.0-300.apk"))
        assertEquals("1.2.3" to 10204, UpdateRules.assetVersion("betterauto-1.2.3-10204.APK"))
        assertEquals("0.3.0" to null, UpdateRules.assetVersion("BetterAuto-0.3.0.apk"))
        assertNull(UpdateRules.assetVersion("BetterAuto-latest.apk"))
        assertNull(UpdateRules.assetVersion("Other-0.3.0-300.apk"))
        assertEquals("0.3.1" to 301, UpdateRules.tagVersion("v0.3.1-301"))
        assertEquals("0.3.1" to null, UpdateRules.tagVersion("v0.3.1"))
        assertNull(UpdateRules.tagVersion("nightly"))
        assertEquals(302, UpdateRules.bodyVersionCode("Fixes.\n\nversionCode: 302\n"))
        assertNull(UpdateRules.bodyVersionCode("No code here"))
        assertEquals(10203, UpdateRules.codeOf("1.2.3"))
        assertEquals(300, UpdateRules.codeOf("0.3.0"))
        assertNull(UpdateRules.codeOf("1.2"))
    }

    private fun release(tag: String, body: String, vararg assets: String) = """{
      "tag_name":"$tag","name":"BetterAuto $tag","draft":false,"prerelease":false,"body":${if (body == "null") "null" else "\"$body\""},
      "assets":[${assets.joinToString(",") { """{"name":"$it","url":"https://api.github.com/repos/o/r/releases/assets/${it.length}",
        "browser_download_url":"https://github.com/o/r/releases/download/$tag/$it","size":1234}""" }}]
    }"""

    @Test
    fun releaseJson() {
        val r = UpdateRules.parseRelease(release("v0.3.1-301", "Notes", "BetterAuto-0.3.1-301.apk", "checksums.txt"))
        assertEquals("v0.3.1-301", r.tag)
        assertEquals("Notes", r.body)
        assertEquals(2, r.assets.size)
        assertEquals(1234L, r.assets[0].size)
        assertEquals("", UpdateRules.parseRelease(release("v1", "null")).body)
        val u = UpdateRules.pick(r)!!
        assertEquals("0.3.1", u.versionName)
        assertEquals(301, u.versionCode)
        assertEquals("BetterAuto-0.3.1-301.apk", u.asset.name)
        assertEquals("https://api.github.com/repos/o/r/releases/assets/24" to true, UpdateRules.downloadUrl(u.asset))
    }

    @Test
    fun codeFromAssetThenTagThenBodyThenName() {
        assertEquals(305, UpdateRules.pick(UpdateRules.parseRelease(release("v0.3.0-1", "versionCode: 2", "BetterAuto-0.3.4-305.apk")))!!.versionCode)
        assertEquals(304, UpdateRules.pick(UpdateRules.parseRelease(release("v0.3.4-304", "", "BetterAuto-0.3.4.apk")))!!.versionCode)
        assertEquals(303, UpdateRules.pick(UpdateRules.parseRelease(release("v0.3.3", "versionCode: 303", "app-debug.apk")))!!.versionCode)
        assertEquals(10203, UpdateRules.pick(UpdateRules.parseRelease(release("v1.2.3", "", "BetterAuto-1.2.3.apk")))!!.versionCode)
        // The conventional name wins over another APK
        assertEquals("BetterAuto-0.4.0-400.apk", UpdateRules.pick(UpdateRules.parseRelease(release("v0.4.0-400", "", "app-debug.apk", "BetterAuto-0.4.0-400.apk")))!!.asset.name)
        assertNull(UpdateRules.pick(UpdateRules.parseRelease(release("v0.4.0", "", "notes.txt"))))
        assertNull(UpdateRules.pick(UpdateRules.parseRelease(release("nightly", "", "app.apk"))))
    }

    @Test
    fun newerAndSigner() {
        val u = UpdateRules.pick(UpdateRules.parseRelease(release("v0.3.1-301", "", "BetterAuto-0.3.1-301.apk")))!!
        assertTrue(UpdateRules.isNewer(u, 300))
        assertFalse(UpdateRules.isNewer(u, 301))
        assertFalse(UpdateRules.isNewer(u, 400))
        assertTrue(UpdateRules.sameSigner(listOf("AB12"), listOf("ab12")))
        assertFalse(UpdateRules.sameSigner(listOf("ab12"), listOf("cd34")))
        assertFalse(UpdateRules.sameSigner(listOf("ab12"), listOf("ab12", "cd34")))
        assertFalse(UpdateRules.sameSigner(emptyList(), emptyList()))
        assertFalse(UpdateRules.sameSigner(listOf("ab12"), emptyList()))
    }

    @Test
    fun downloadOnlyFromGitHub() {
        val api = ReleaseAsset("a.apk", "https://api.github.com/repos/o/r/releases/assets/1", "https://github.com/o/r/a.apk", 1)
        assertEquals(api.apiUrl to true, UpdateRules.downloadUrl(api))
        assertEquals("https://github.com/o/r/a.apk" to false, UpdateRules.downloadUrl(api.copy(apiUrl = "https://evil.example/x")))
        assertNull(UpdateRules.downloadUrl(api.copy(apiUrl = "", downloadUrl = "http://evil.example/a.apk")))
    }
}
