package mt.marvin.meds

import android.app.Activity
import android.content.Context
import android.widget.TextView
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

/** The Google Play version: Play itself downloads and installs, in its own screen over the app. Only runs when you tap the button. */
object Updater {
    fun current(c: Context): Long = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode

    fun tap(a: Activity, status: TextView, b: TextView) {
        b.isEnabled = false
        status.text = "Checking…"
        val play = AppUpdateManagerFactory.create(a)
        play.appUpdateInfo
            .addOnSuccessListener { info ->
                b.isEnabled = true
                val now = info.updateAvailability()
                if (now != UpdateAvailability.UPDATE_AVAILABLE && now != UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                    status.text = "Build ${current(a)} is the newest."
                } else {
                    status.text = "Build ${current(a)}"
                    play.startUpdateFlow(info, a, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build())
                        .addOnFailureListener { status.text = "Google Play couldn't start the update. Try again." }
                }
            }
            .addOnFailureListener { b.isEnabled = true; status.text = "Couldn't check with Google Play. Are you online?" }
    }
}
