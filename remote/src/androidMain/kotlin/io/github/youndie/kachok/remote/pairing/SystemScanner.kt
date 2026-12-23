package io.github.youndie.kachok.remote.pairing

import android.content.Context
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.youndie.kachok.remote.pairing.Scanner.Scan
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * The scanner of Google Play services. It draws itself and has the camera, so this app asks for no camera.
 * On a phone without those services there is none, and the person types.
 */
public class SystemScanner(
    private val context: Context,
) : Scanner {
    private val scanner =
        GmsBarcodeScanning.getClient(
            context,
            GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        )

    /**
     * Asks Play services to have the scanner ready. A shop does that when it installs the app; an app that
     * came from anywhere else would first hear of it at the first press.
     */
    public fun fetch() {
        ModuleInstall
            .getClient(context)
            .installModules(ModuleInstallRequest.newBuilder().addApi(scanner).build())
            .addOnFailureListener { Log.w("kachok", "the scanner cannot be fetched", it) }
    }

    override suspend fun scan(): Scan =
        suspendCancellableCoroutine { waiting ->
            scanner
                .startScan()
                .addOnSuccessListener { waiting.resume(Scan.Read(it.rawValue.orEmpty())) }
                .addOnCanceledListener { waiting.resume(Scan.Cancelled) }
                .addOnFailureListener { waiting.resume(whatFailed(it)) }
        }

    private fun whatFailed(failure: Exception): Scan {
        Log.w("kachok", "the scanner did not scan", failure)
        return when ((failure as? MlKitException)?.errorCode) {
            MlKitException.CODE_SCANNER_CANCELLED -> Scan.Cancelled
            MlKitException.CODE_SCANNER_CAMERA_PERMISSION_NOT_GRANTED -> Scan.NoCamera
            MlKitException.CODE_SCANNER_UNAVAILABLE -> if (hasServices()) Scan.NotYet else Scan.NoScanner
            else -> Scan.NoScanner
        }
    }

    /** Without them nothing is on its way either. */
    private fun hasServices(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
}
