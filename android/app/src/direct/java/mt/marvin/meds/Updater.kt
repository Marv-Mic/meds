package mt.marvin.meds

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL

/** Checks the GitHub release for a newer build and installs it in place. Only runs when you tap the button. */
object Updater {
    private const val BASE = "https://github.com/Marv-Mic/meds/releases/download/latest/"

    private fun open(url: String): HttpURLConnection {
        val con = URL(url).openConnection() as HttpURLConnection
        con.instanceFollowRedirects = true
        con.connectTimeout = 10000
        con.readTimeout = 30000
        return con
    }

    fun current(c: Context): Long = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode

    /** Newest build number on GitHub, or null if it can't be read. */
    fun latest(): Long? = try {
        val con = open(BASE + "version.txt")
        try { con.inputStream.bufferedReader().use { it.readText().trim().toLong() } } finally { con.disconnect() }
    } catch (e: Exception) { null }

    fun tap(a: Activity, status: TextView, b: TextView) {
        b.isEnabled = false
        status.text = "Checking…"
        Thread {
            val n = latest()
            a.runOnUiThread {
                b.isEnabled = true
                val mine = current(a)
                when {
                    n == null -> status.text = "Couldn't check. Are you online?"
                    n <= mine -> status.text = "Build $mine is the newest."
                    else -> {
                        status.text = "Build $n is ready."
                        b.text = "Update now"
                        Ui.style(b, true)
                        b.setOnClickListener { update(a, status, b) }
                    }
                }
            }
        }.start()
    }

    private fun update(a: Activity, status: TextView, b: TextView) {
        if (!a.packageManager.canRequestPackageInstalls()) {
            Ui.toast(a, "Allow Remind to install its own updates, then come back.")
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        b.isEnabled = false
        status.text = "Downloading…"
        Thread {
            val err = try { install(a); null } catch (e: Exception) { e.message ?: "unknown problem" }
            a.runOnUiThread { b.isEnabled = true; status.text = if (err == null) "Installing…" else "Update failed: $err" }
        }.start()
    }

    /** Run in the background. Downloads the APK and hands it to Android's installer. */
    fun install(c: Context) {
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            val con = open(BASE + "meds.apk")
            try {
                con.inputStream.use { input ->
                    session.openWrite("app.apk", 0, -1).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
            } finally { con.disconnect() }
            val pi = PendingIntent.getBroadcast(c, 20, Intent(c, UpdateReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pi.intentSender)
        }
    }
}

/** Gets the installer's result; if Android wants a confirmation tap, shows it. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { c.startActivity(confirm) } catch (_: Exception) {}
            }
            PackageInstaller.STATUS_SUCCESS -> Ui.toast(c, "Remind updated")
            else -> Ui.toast(c, "Update failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown"))
        }
    }
}
