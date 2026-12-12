package dev.boltnative.update

import org.json.JSONObject

/**
 * What a GitHub release of Bolt Native offers, read from the "latest release" API answer and the
 * release's update.json asset (written by CI: .github/workflows/android.yml, job "release").
 *
 * update.json is the contract, not the tag name: it carries the versionCode Android compares,
 * the APK asset's name and its SHA-256, so a download is checked before it is installed.
 */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String,
    val minSdk: Int,
    val changelog: String,
    val publishedAt: String,
    val htmlUrl: String,
) {
    fun isNewerThan(installedCode: Int): Boolean = versionCode > installedCode

    companion object {
        const val MANIFEST_ASSET = "update.json"

        /** Asset name -> download URL of the release, from the GitHub API answer. */
        fun assets(releaseJson: String): Map<String, Pair<String, Long>> {
            val arr = JSONObject(releaseJson).optJSONArray("assets") ?: return emptyMap()
            return (0 until arr.length()).associate { i ->
                val a = arr.getJSONObject(i)
                a.getString("name") to (a.getString("browser_download_url") to a.optLong("size"))
            }
        }

        /**
         * Builds the update from the release answer and the text of its update.json.
         * Throws IllegalArgumentException with a readable reason when something is off.
         */
        fun parse(releaseJson: String, manifestJson: String): UpdateInfo {
            val release = JSONObject(releaseJson)
            val m = JSONObject(manifestJson)
            require(m.optInt("format") == 1) { "update.json: formato non supportato" }
            val apkName = m.getString("apk")
            val assets = assets(releaseJson)
            val (url, size) = assets[apkName] ?: throw IllegalArgumentException("la release non contiene $apkName")
            val sha = m.getString("sha256").lowercase()
            require(sha.length == 64 && sha.all { it in "0123456789abcdef" }) { "update.json: sha256 non valido" }
            return UpdateInfo(
                versionCode = m.getInt("versionCode"),
                versionName = m.getString("versionName"),
                apkUrl = url,
                apkSize = size,
                sha256 = sha,
                minSdk = m.optInt("minSdk", 28),
                changelog = release.optString("body").trim().ifEmpty { "Nessuna nota per questa versione." },
                publishedAt = release.optString("published_at"),
                htmlUrl = release.optString("html_url"),
            )
        }

        /**
         * The changelog as display blocks: headings ("## ..."), bullets ("- ...", "* ...") and
         * paragraphs. A tiny Markdown subset is all release notes need on a handheld screen.
         */
        fun changelogBlocks(markdown: String): List<Block> =
            markdown.lines().map { it.trimEnd() }.filter { it.isNotBlank() && !it.startsWith("<!--") }.map { line ->
                val t = line.trimStart()
                when {
                    t.startsWith("#") -> Block.Heading(t.trimStart('#').trim())
                    t.startsWith("- ") || t.startsWith("* ") -> Block.Bullet(stripInline(t.substring(2)))
                    else -> Block.Text(stripInline(t))
                }
            }

        private fun stripInline(s: String) = s.replace("**", "").replace("`", "")
    }

    sealed interface Block {
        data class Heading(val text: String) : Block
        data class Bullet(val text: String) : Block
        data class Text(val text: String) : Block
    }
}
