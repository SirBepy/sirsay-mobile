package com.github.gafiatulin.parakeetflow.llm.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Turns a secret into bytes that are safe to write to disk, and back. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(sealed: ByteArray): ByteArray
}

/**
 * AES-GCM with a key that lives in the Android Keystore and never leaves it, so the file the
 * cipher produces is useless on another phone or in a backup.
 */
class KeystoreCipher(private val alias: String = ALIAS) : SecretCipher {

    private companion object {
        const val ALIAS = "sirsay_cloud_cleanup_key_v1"
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(sealed: ByteArray): ByteArray {
        require(sealed.size > IV_BYTES) { "too short" }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed.copyOfRange(0, IV_BYTES)))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }
}

/**
 * The one place the user's cloud API key is kept: an encrypted file in the app's private files.
 * It is never written to preferences, History, a log or a backup (the backup rules exclude
 * [FILE_NAME]), and the plain key lives in memory only while the app runs.
 */
@Singleton
class CloudKeyStore internal constructor(
    private val file: File,
    private val cipher: SecretCipher
) {

    @Inject
    constructor(@ApplicationContext context: Context) :
        this(File(context.filesDir, FILE_NAME), KeystoreCipher())

    companion object {
        /** Named in res/xml/backup_rules.xml and data_extraction_rules.xml. */
        const val FILE_NAME = "cloud_key.bin"

        /** Header values cannot hold spaces or control characters, and real keys never do. */
        internal fun isUsableKey(key: String) = key.isNotEmpty() && key.all { it.code in 0x21..0x7E }
    }

    private val mutex = Mutex()

    @Volatile
    private var cached: String? = null

    @Volatile
    private var loaded = false

    /** The key, or null when none is saved or it can no longer be decrypted. */
    suspend fun read(): String? {
        if (loaded) return cached
        return locked {
            if (!loaded) {
                val result = runCatching {
                    if (file.exists()) String(cipher.decrypt(file.readBytes()), Charsets.UTF_8) else null
                }
                // A failed read is not remembered: the Keystore can be briefly unavailable, and a
                // cached "no key" would last until the app restarts.
                cached = result.getOrNull()
                loaded = result.isSuccess
            }
            cached
        }
    }

    suspend fun has(): Boolean = read() != null

    /** Saves [key] encrypted; false when it has characters a header cannot carry. */
    suspend fun save(key: String): Boolean {
        val clean = key.trim()
        if (!isUsableKey(clean)) return false
        return locked {
            val temp = File(file.parentFile, "$FILE_NAME.tmp")
            val ok = runCatching {
                temp.writeBytes(cipher.encrypt(clean.toByteArray(Charsets.UTF_8)))
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }.isSuccess
            if (ok) {
                cached = clean
                loaded = true
            } else {
                temp.delete()
            }
            ok
        }
    }

    suspend fun clear() {
        locked {
            // If the file cannot be deleted, an empty one still cannot be decrypted back into the key.
            if (!file.delete() && file.exists()) runCatching { file.writeBytes(ByteArray(0)) }
            cached = null
            loaded = true
        }
    }

    private suspend fun <T> locked(block: () -> T): T =
        mutex.withLock { withContext(Dispatchers.IO) { block() } }
}
