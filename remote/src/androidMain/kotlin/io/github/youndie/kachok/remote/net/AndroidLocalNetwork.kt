package io.github.youndie.kachok.remote.net

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * `ACCESS_LOCAL_NETWORK`, which an app that targets API 37 has to be given by a person before it may
 * connect to the computer. A phone older than that has no such permission.
 */
public class AndroidLocalNetwork(
    private val context: Context,
) : LocalNetwork {
    override fun isPermitted(): Boolean =
        Build.VERSION.SDK_INT < SINCE ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    public companion object {
        /** What the screen that asks for it names. */
        public const val PERMISSION: String = "android.permission.ACCESS_LOCAL_NETWORK"
        private const val SINCE = 37
    }
}
