package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudKeyStore
import com.github.gafiatulin.parakeetflow.llm.cloud.SecretCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CloudKeyStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    // Made up for these tests; it is not a real key.
    private val fakeKey = "FAKE-test-key-not-a-real-credential"

    // Stands in for the Android Keystore, which a unit test cannot reach: reversible and unreadable.
    private class FakeCipher : SecretCipher {
        override fun encrypt(plain: ByteArray) = byteArrayOf(7) + plain.map { (it.toInt() xor 0x5A).toByte() }
        override fun decrypt(sealed: ByteArray): ByteArray {
            require(sealed.firstOrNull() == 7.toByte()) { "not ours" }
            return sealed.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private val file get() = File(folder.root, CloudKeyStore.FILE_NAME)

    private fun store() = CloudKeyStore(file, FakeCipher())

    @Test
    fun `no key is saved until the user saves one`() = runBlocking {
        assertNull(store().read())
        assertFalse(store().has())
    }

    @Test
    fun `a saved key survives a restart`() = runBlocking {
        assertTrue(store().save("  $fakeKey  "))
        assertEquals(fakeKey, store().read())
    }

    @Test
    fun `the file on disk does not hold the key as plain text`() = runBlocking {
        store().save(fakeKey)
        val bytes = file.readBytes()
        assertTrue(bytes.isNotEmpty())
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains(fakeKey))
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("FAKE"))
    }

    @Test
    fun `a file that cannot be decrypted counts as no key`() = runBlocking {
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertNull(store().read())
    }

    @Test
    fun `a failed read is tried again instead of staying no key until restart`() = runBlocking {
        var broken = true
        val flaky = object : SecretCipher {
            private val real = FakeCipher()
            override fun encrypt(plain: ByteArray) = real.encrypt(plain)
            override fun decrypt(sealed: ByteArray): ByteArray {
                if (broken) throw IllegalStateException("keystore not ready")
                return real.decrypt(sealed)
            }
        }
        CloudKeyStore(file, FakeCipher()).save(fakeKey)
        val store = CloudKeyStore(file, flaky)
        assertNull(store.read())
        broken = false
        assertEquals(fakeKey, store.read())
    }

    @Test
    fun `clearing removes the file and the key`() = runBlocking {
        val store = store()
        store.save(fakeKey)
        store.clear()
        assertFalse(file.exists())
        assertNull(store.read())
        assertNull(store().read())
    }

    @Test
    fun `a key with spaces or control characters is refused and nothing is written`() = runBlocking {
        val store = store()
        assertFalse(store.save("sk test"))
        assertFalse(store.save("sk-test\nsecond line"))
        assertFalse(store.save("   "))
        assertFalse(file.exists())
    }

    @Test
    fun `the key is never part of the settings or their text`() {
        val settings = UserSettings(cloudCleanupEnabled = true, cloudModel = "a-model")
        assertFalse(settings.toString().contains(fakeKey))
        assertFalse(settings.cloudConfig.toString().contains(fakeKey))
        // No settings property can hold a key: the only secret-like one is the old model download token.
        val names = UserSettings::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(names.none { "apikey" in it || "cloudkey" in it || "secret" in it })
    }

    @Test
    fun `the preferences file has no entry for the cloud key`() {
        val source = File("src/main/java/com/github/gafiatulin/parakeetflow/core/preferences/PreferencesDataStore.kt").readText()
        val keyNames = Regex("PreferencesKey\\(\"([^\"]+)\"\\)").findAll(source).map { it.groupValues[1] }.toList()
        assertTrue(keyNames.any { it.startsWith("cloud_cleanup_") })
        assertTrue(keyNames.none { "cloud" in it && ("key" in it || "secret" in it || "token" in it) })
    }
}
