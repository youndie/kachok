package io.github.youndie.kachok.remote.pairing

import android.content.Context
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
    override suspend fun scan(): Scan =
        suspendCancellableCoroutine { waiting ->
            val onlyQr = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning
                .getClient(context, onlyQr)
                .startScan()
                .addOnSuccessListener { waiting.resume(Scan.Read(it.rawValue.orEmpty())) }
                .addOnCanceledListener { waiting.resume(Scan.Cancelled) }
                .addOnFailureListener { waiting.resume(whatFailed(it)) }
        }

    private fun whatFailed(failure: Exception): Scan =
        when ((failure as? MlKitException)?.errorCode) {
            MlKitException.CODE_SCANNER_CANCELLED -> Scan.Cancelled
            MlKitException.CODE_SCANNER_CAMERA_PERMISSION_NOT_GRANTED -> Scan.NoCamera
            else -> Scan.NoScanner
        }
}
