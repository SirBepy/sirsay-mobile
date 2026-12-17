package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.llm.cloud.CloudKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The manifest is what keeps the cloud key out of backups and the app off the network beyond INTERNET. */
class CloudManifestTest {

    private val manifest = File("src/main/AndroidManifest.xml").readText()

    @Test
    fun `backups stay off and the key file is excluded from every backup path`() {
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        for (rules in listOf("data_extraction_rules.xml", "backup_rules.xml")) {
            val text = File("src/main/res/xml/$rules").readText()
            assertTrue("$rules must exclude the key file", text.contains("path=\"${CloudKeyStore.FILE_NAME}\""))
        }
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
    }

    @Test
    fun `internet is requested once and no other network permission is added`() {
        val permissions = Regex("<uses-permission android:name=\"([^\"]+)\"").findAll(manifest)
            .map { it.groupValues[1].substringAfterLast('.') }.toList()
        assertEquals(1, permissions.count { it == "INTERNET" })
        assertEquals(
            setOf(
                "RECORD_AUDIO", "SYSTEM_ALERT_WINDOW", "POST_NOTIFICATIONS", "FOREGROUND_SERVICE",
                "FOREGROUND_SERVICE_MICROPHONE", "VIBRATE", "INTERNET"
            ),
            permissions.toSet()
        )
    }
}
