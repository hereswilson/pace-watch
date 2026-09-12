package dev.wilson.pacewatch.phone

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.backup.BackupBundle
import dev.wilson.pacewatch.phone.data.*
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class UpgradeProbe

@UpgradeProbe
class PhoneUpgradeProbe {
    @Test
    fun preserveInstalledData() =
        runBlocking<Unit> {
            check(android.os.Build.PRODUCT.startsWith("sdk_gphone")) { "Phone emulator only" }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val args = InstrumentationRegistry.getArguments()
            val phase = args.getString("upgradePhase")
            check(phase in setOf("prepare", "verify"))
            val token = args.getString("upgradeToken")!!
            java.util.UUID.fromString(token)
            val now = System.currentTimeMillis() / 1000
            val claims =
                JSONObject()
                    .put("iss", RunnaPasswordAuth.ISSUER)
                    .put("aud", RunnaPasswordAuth.CLIENT)
                    .put("token_use", "id")
                    .put("sub", "upgrade-synthetic")
                    .put("iat", now)
                    .put("exp", now + 86400)
            val jwt =
                "header." +
                    Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(claims.toString().toByteArray()) +
                    ".signature"
            val client =
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val response =
                            if (chain.request().url.host.startsWith("cognito"))
                                JSONObject()
                                    .put(
                                        "AuthenticationResult",
                                        JSONObject()
                                            .put("IdToken", jwt)
                                            .put("RefreshToken", "synthetic-upgrade-refresh"),
                                    )
                                    .toString()
                            else """{"data":{"userProfile":{"id":"upgrade-synthetic"}}}"""
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("synthetic")
                            .body(response.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    .build()
            val account = PhoneAccountStore(context, RunnaPasswordAuth(client))
            val encrypted = File(context.noBackupFilesDir, "runna-account.enc")
            val marker = File(context.filesDir, "upgrade-fixture.json")
            val backups = PhoneStore(context)
            fun hash(file: File) =
                MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") {
                    "%02x".format(it)
                }
            try {
                if (phase == "prepare") {
                    check(!account.current().connected) {
                        "Refusing to replace an existing account"
                    }
                    check(!marker.exists())
                    account.signIn("synthetic@example.com", "synthetic-password".toCharArray())
                    val zip = File(context.cacheDir, "upgrade-source.zip")
                    InstrumentationRegistry.getInstrumentation()
                        .context
                        .assets
                        .open("watch-backup.zip")
                        .use { input -> zip.outputStream().use { input.copyTo(it) } }
                    val id =
                        java.util.zip.ZipFile(zip).use { archive ->
                            JSONObject(
                                    archive
                                        .getInputStream(archive.getEntry("manifest.json"))
                                        .bufferedReader()
                                        .use { it.readText() }
                                )
                                .getString("id")
                        }
                    val digest = BackupBundle.digest(zip)
                    zip.inputStream().use { BackupBundle.receive(backups.root, id, digest, it) }
                    marker.writeText(
                        JSONObject()
                            .put("token", token)
                            .put("encrypted", hash(encrypted))
                            .put("id", id)
                            .put("digest", digest)
                            .put(
                                "recording",
                                hash(File(backups.root, "$id/$digest/recording.json")),
                            )
                            .toString()
                    )
                } else {
                    val expected = JSONObject(marker.readText())
                    assertEquals(token, expected.getString("token"))
                    assertEquals(expected.getString("encrypted"), hash(encrypted))
                    assertTrue(account.current().connected)
                    val id = expected.getString("id")
                    val digest = expected.getString("digest")
                    val saved = backups.list(0).single { it.id == id && it.digest == digest }
                    assertEquals(5000.0, saved.distance, 0.0)
                    assertEquals(
                        expected.getString("recording"),
                        hash(File(backups.root, "$id/$digest/recording.json")),
                    )
                    assertTrue(account.check().connected)
                    account.signOut()
                    marker.delete()
                }
            } finally {
                client.dispatcher.executorService.shutdown()
            }
        }
}
