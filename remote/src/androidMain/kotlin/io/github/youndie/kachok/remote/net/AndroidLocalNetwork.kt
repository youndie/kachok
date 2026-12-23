package io.github.youndie.kachok.remote.net

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * `ACCESS_LOCAL_NETWORK`, which an app that targets API 37 has to be given by a person before it may
 * connect to the computer. A phone older than that has no such permission.
 */
public class AndroidLocalNetwork(
    private val activity: Activity,
    /** Shows the system's question for a permission; only an activity can. */
    private val askFor: suspend (String) -> Boolean,
) : LocalNetwork {
    override fun isPermitted(): Boolean =
        Build.VERSION.SDK_INT < SINCE ||
            activity.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    override suspend fun ask(): Boolean = isPermitted() || askFor(PERMISSION)

    override fun openSettings() {
        val page =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        // In the app's own task: in a new one, back leads to whatever the person last had open in the
        // settings, and not here.
        activity.startActivity(page)
    }

    private companion object {
        const val PERMISSION: String = "android.permission.ACCESS_LOCAL_NETWORK"
        const val SINCE = 37
    }
}
