package io.github.youndie.kachok.remote.pairing

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import io.github.youndie.kachok.remote.net.Pairing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One file, sealed with a key that Android keeps and does not give out, not even to this app. What is in
 * the file is of no use on another phone or to somebody who only has the file.
 */
public class AndroidPairingStore(
    context: Context,
) : PairingStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "pairing"))

    override suspend fun read(): Pairing? =
        withContext(Dispatchers.IO) {
            if (!file.baseFile.exists()) return@withContext null
            try {
                val sealed = file.readFully()
                val nonce = GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES)
                val open = cipher(Cipher.DECRYPT_MODE, nonce).doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
                Json.decodeFromString<Pairing>(open.decodeToString())
            } catch (unreadable: IOException) {
                unread(unreadable)
            } catch (unsealable: GeneralSecurityException) {
                unread(unsealable)
            } catch (unknown: SerializationException) {
                unread(unknown)
            } catch (tooShort: IllegalArgumentException) {
                unread(tooShort)
            }
        }

    /** The person is asked to pair, which is what mends every one of these. */
    private fun unread(problem: Exception): Pairing? {
        Log.w(TAG, "the pairing on this phone cannot be read", problem)
        return null
    }

    override suspend fun write(pairing: Pairing): Unit =
        withContext(Dispatchers.IO) {
            val cipher = cipher(Cipher.ENCRYPT_MODE, null)
            val sealed = cipher.iv + cipher.doFinal(Json.encodeToString(pairing).encodeToByteArray())
            val stream = file.startWrite()
            try {
                stream.write(sealed)
                file.finishWrite(stream)
            } catch (unwritable: IOException) {
                file.failWrite(stream)
                throw unwritable
            }
        }

    override suspend fun forget(): Unit =
        withContext(Dispatchers.IO) {
            file.delete()
            KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY)
        }

    private fun cipher(
        mode: Int,
        nonce: GCMParameterSpec?,
    ): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key(), nonce) }

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keys.getKey(KEY, null) as SecretKey?)?.let { return it }
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build(),
                )
            }.generateKey()
    }

    private companion object {
        const val TAG = "kachok"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY = "pairing"
        const val TAG_BITS = 128
        const val NONCE_BYTES = 12
    }
}
