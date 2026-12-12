package dev.boltnative.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.boltnative.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Self-update from the project's GitHub releases, like Peanuts Native's "App updates":
 *  - at start (once per 6 h at most) and from Settings → "Cerca aggiornamenti";
 *  - shows the release notes; downloads the APK with progress; checks its SHA-256 against
 *    update.json; installs it with the system installer (PackageInstaller), which keeps every
 *    game, driver and save because the APK is signed with the same key.
 *
 * Only api.github.com and GitHub's release download host are contacted; nothing else, and no
 * account is needed (the public API allows 60 calls an hour per address, far above one check).
 */
class Updater(private val context: Context) {

    sealed interface Check {
        data class Available(val info: UpdateInfo) : Check
        data object UpToDate : Check
        data class Failed(val reason: String) : Check
    }

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }

    val installedCode: Int get() = BuildConfig.VERSION_CODE
    val repo: String get() = BuildConfig.UPDATE_REPO

    var checkAtStart: Boolean
        get() = prefs.getBoolean("checkAtStart", true)
        set(v) = prefs.edit().putBoolean("checkAtStart", v).apply()

    /** A version the user chose to skip with "Salta questa versione". */
    var skippedCode: Int
        get() = prefs.getInt("skippedCode", 0)
        set(v) = prefs.edit().putInt("skippedCode", v).apply()

    /** Whether the start-up check is due (not more than every 6 hours). */
    fun startupCheckDue(): Boolean =
        checkAtStart && System.currentTimeMillis() - prefs.getLong("lastCheck", 0) > 6 * 3600_000L

    /** Network: call from a background thread. `force` ignores "skip this version". */
    fun check(force: Boolean): Check = try {
        prefs.edit().putLong("lastCheck", System.currentTimeMillis()).apply()
        val release = get("https://api.github.com/repos/$repo/releases/latest")
        val manifestUrl = UpdateInfo.assets(release)[UpdateInfo.MANIFEST_ASSET]?.first
            ?: return Check.Failed("L'ultima release non ha update.json")
        val info = UpdateInfo.parse(release, get(manifestUrl))
        when {
            !info.isNewerThan(installedCode) -> Check.UpToDate
            info.minSdk > Build.VERSION.SDK_INT -> Check.Failed("La versione ${info.versionName} richiede Android più recente")
            !force && info.versionCode == skippedCode -> Check.UpToDate
            else -> Check.Available(info)
        }
    } catch (e: Exception) {
        Check.Failed("Controllo aggiornamenti non riuscito: ${e.message}")
    }

    /**
     * Downloads the APK (resuming is not worth it at ~100 MB on Wi-Fi; a failed download starts
     * over) and checks its SHA-256. Returns the verified file. `onProgress` false = cancel.
     */
    fun download(info: UpdateInfo, onProgress: (Long, Long) -> Boolean): File {
        val out = File(updatesDir, "bolt-native-${info.versionCode}.apk")
        val part = File(out.path + ".part")
        if (out.exists() && sha256(out) == info.sha256) return out
        out.delete()
        val conn = open(info.apkUrl)
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.apkSize
        val digest = MessageDigest.getInstance("SHA-256")
        conn.inputStream.use { input ->
            part.outputStream().buffered(1 shl 16).use { o ->
                val buf = ByteArray(1 shl 16)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    digest.update(buf, 0, n)
                    done += n
                    if (!onProgress(done, total)) {
                        part.delete()
                        throw InterruptedException("Download annullato")
                    }
                }
            }
        }
        val got = digest.digest().joinToString("") { "%02x".format(it) }
        if (got != info.sha256) {
            part.delete()
            throw IllegalStateException("Il file scaricato non corrisponde (SHA-256): riprova")
        }
        require(part.renameTo(out)) { "Impossibile salvare l'aggiornamento" }
        // Keep the notes to show them as "Novità" after the update.
        prefs.edit().putInt("pendingCode", info.versionCode).putString("pendingNotes", info.changelog)
            .putString("pendingName", info.versionName).apply()
        return out
    }

    /** Android asks the user once to allow installs from Bolt ("app sconosciute"). */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Hands the APK to the system installer; the result arrives in [InstallResultReceiver]. */
    fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("bolt-native.apk", 0, apk.length()).use { out ->
                    input.copyTo(out, 1 shl 16)
                    session.fsync(out)
                }
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    /**
     * After an update: the notes of the version now running, shown once ("Novità"), then cleared.
     * Returns (versionName, notes) or null.
     */
    fun takeWhatsNew(): Pair<String, String>? {
        val code = prefs.getInt("pendingCode", 0)
        if (code == 0 || code > installedCode) return null
        val notes = prefs.getString("pendingNotes", null)
        val name = prefs.getString("pendingName", BuildConfig.VERSION_NAME) ?: BuildConfig.VERSION_NAME
        prefs.edit().remove("pendingCode").remove("pendingNotes").remove("pendingName").apply()
        updatesDir.listFiles()?.forEach { it.delete() } // the installed APK is no longer needed
        return if (code == installedCode && notes != null) name to notes else null
    }

    private fun open(url: String): HttpURLConnection {
        var current = URL(url)
        repeat(5) {
            val c = current.openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = false // GitHub redirects across hosts: follow by hand
            c.setRequestProperty("User-Agent", "BoltNative/${BuildConfig.VERSION_NAME}")
            c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: error("redirect senza destinazione")
                require(loc.startsWith("https://")) { "redirect non sicuro" }
                c.disconnect()
                current = URL(loc)
                return@repeat
            }
            if (code == 403 || code == 429) error("GitHub limita le richieste, riprova più tardi")
            if (code !in 200..299) error("HTTP $code")
            return c
        }
        error("troppi redirect")
    }

    private fun get(url: String): String = open(url).let { c ->
        c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    private fun sha256(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                d.update(buf, 0, n)
            }
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Receives the system installer's answer; asks the user to confirm when Android requires it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app restarts as the new version
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "installazione non riuscita"
                android.widget.Toast.makeText(context, "Aggiornamento: $msg", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
