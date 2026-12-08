package com.simoneluconi.betterauto.update

import org.json.JSONObject

/** A GitHub release, as far as the updater needs it. */
data class Release(val tag: String, val name: String, val body: String, val assets: List<ReleaseAsset>)

/** A file of a release: [apiUrl] downloads it with a token too (private repositories), [downloadUrl] only when public. */
data class ReleaseAsset(val name: String, val apiUrl: String, val downloadUrl: String, val size: Long)

/** The APK a release offers, with the version it carries. */
data class Update(val versionName: String, val versionCode: Int, val tag: String, val asset: ReleaseAsset, val notes: String)

/**
 * The updater's pure rules: which repository, which release file is the app, which version it is. Tested without
 * Android.
 *
 * The convention (what `scripts/publish-release.sh` makes): tag `v<versionName>-<versionCode>`, one asset
 * `BetterAuto-<versionName>-<versionCode>.apk`. Older releases (tag `v1.2.3`, asset `BetterAuto-1.2.3.apk`) are read
 * too: a `versionCode: N` line in the notes, else the code the version name gives (1.2.3 -> 10203, as in
 * `app/build.gradle.kts`).
 */
object UpdateRules {
    const val DEFAULT_REPO = "TheGeekyM/BetterAuto"
    const val API = "https://api.github.com/"

    /** GitHub's own limits: an owner of letters, digits and dashes; a repository of letters, digits, '.', '_', '-'. */
    private val RepoPattern = Regex("^[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}$")
    private val AssetPattern = Regex("^BetterAuto-(\\d+(?:\\.\\d+)*)(?:-(\\d+))?\\.apk$", RegexOption.IGNORE_CASE)
    private val TagPattern = Regex("^v?(\\d+(?:\\.\\d+)*)(?:-(\\d+))?$", RegexOption.IGNORE_CASE)
    private val BodyCode = Regex("(?i)version\\s*code\\s*[:=]\\s*(\\d+)")

    /** "owner/name" from what was typed (also a github.com link); null when it is not one. */
    fun repo(input: String): String? {
        val s = input.trim()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.").removePrefix("github.com/")
            .trimEnd('/').removeSuffix(".git")
        if (!RepoPattern.matches(s)) return null
        val name = s.substringAfter('/')
        return s.takeUnless { name == "." || name == ".." }
    }

    /** The latest release, on GitHub's API only (the one host a token is ever sent to). */
    fun latestUrl(repo: String): String = "${API}repos/$repo/releases/latest"

    /** The version code `app/build.gradle.kts` gives a version name: 1.2.3 -> 10203. */
    fun codeOf(versionName: String): Int? {
        val parts = versionName.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size != 3 || parts.any { it !in 0..99 } || parts[0] > 2000) return null
        return parts[0] * 10000 + parts[1] * 100 + parts[2]
    }

    /** `BetterAuto-0.3.0-300.apk` -> 0.3.0 and 300; `BetterAuto-0.3.0.apk` -> 0.3.0 and no code. */
    fun assetVersion(name: String): Pair<String, Int?>? =
        AssetPattern.matchEntire(name.trim())?.let { it.groupValues[1] to it.groupValues[2].toIntOrNull() }

    /** `v0.3.0-300` -> 0.3.0 and 300; `v0.3.0` -> 0.3.0 and no code. */
    fun tagVersion(tag: String): Pair<String, Int?>? =
        TagPattern.matchEntire(tag.trim())?.let { it.groupValues[1] to it.groupValues[2].toIntOrNull() }

    /** A "versionCode: 301" line in the release notes. */
    fun bodyVersionCode(body: String): Int? = BodyCode.find(body)?.groupValues?.get(1)?.toIntOrNull()

    /** GitHub's answer for one release. Throws when it is not one. */
    fun parseRelease(json: String): Release {
        val o = JSONObject(json)
        val assets = o.optJSONArray("assets")
        return Release(
            tag = o.getString("tag_name"),
            name = o.optString("name"),
            body = o.optString("body").takeUnless { o.isNull("body") }.orEmpty(),
            assets = (0 until (assets?.length() ?: 0)).mapNotNull { i ->
                val a = assets!!.optJSONObject(i) ?: return@mapNotNull null
                ReleaseAsset(a.optString("name"), a.optString("url"), a.optString("browser_download_url"), a.optLong("size"))
            },
        )
    }

    /**
     * The app in [release]: its APK and version code (from the asset's name, else the tag, else the notes, else the
     * version name). An APK named by the convention wins over another; null when there is none or no code is known.
     */
    fun pick(release: Release): Update? {
        val tag = tagVersion(release.tag)
        return release.assets
            .filter { it.name.endsWith(".apk", ignoreCase = true) }
            .mapNotNull { asset ->
                val named = assetVersion(asset.name)
                val versionName = named?.first ?: tag?.first ?: return@mapNotNull null
                val code = named?.second ?: tag?.second ?: bodyVersionCode(release.body) ?: codeOf(versionName) ?: return@mapNotNull null
                Triple(asset, versionName, code) to (named != null)
            }
            .sortedWith(compareByDescending<Pair<Triple<ReleaseAsset, String, Int>, Boolean>> { it.second }.thenByDescending { it.first.third })
            .firstOrNull()
            ?.first
            ?.let { (asset, name, code) -> Update(name, code, release.tag, asset, release.body) }
    }

    /** Only a higher version code installs over the app (Android refuses a downgrade anyway). */
    fun isNewer(update: Update, installedCode: Long): Boolean = update.versionCode > installedCode

    /**
     * The APK is signed exactly as the installed app (SHA-256 of each signing certificate): anything else, or nothing
     * to compare, is refused.
     */
    fun sameSigner(installed: Collection<String>, apk: Collection<String>): Boolean =
        installed.isNotEmpty() && apk.isNotEmpty() && installed.map { it.lowercase() }.toSet() == apk.map { it.lowercase() }.toSet()

    /** A token goes into an HTTP header: printable ASCII, no spaces. */
    fun tokenLooksValid(token: String): Boolean = token.length in 10..400 && token.all { it in '!'..'~' }

    /** Where an asset is downloaded from: GitHub's API (a token may go with it), else its public link, else nowhere. */
    fun downloadUrl(asset: ReleaseAsset): Pair<String, Boolean>? = when {
        asset.apiUrl.startsWith("${API}repos/") -> asset.apiUrl to true
        asset.downloadUrl.startsWith("https://github.com/") -> asset.downloadUrl to false
        else -> null
    }
}
