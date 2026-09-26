package dev.wilson.pacewatch

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.contracts.Preferences
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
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

/** Separate processes surround a real PackageManager replacement; never an ordinary test. */
@UpgradeProbe
class WatchUpgradeProbe {
    @Test
    fun preserveInstalledData() =
        runBlocking<Unit> {
            check(android.os.Build.PRODUCT.startsWith("sdk_gwear")) { "Watch emulator only" }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val args = InstrumentationRegistry.getArguments()
            val phase = args.getString("upgradePhase")
            check(phase in setOf("prepare", "verify"))
            val token = args.getString("upgradeToken")!!
            java.util.UUID.fromString(token)
            val marker = File(context.filesDir, "upgrade-fixture.json")
            val settings =
                Preferences(
                    miles = false,
                    target = 317,
                    voice = false,
                    zones = listOf(121, 143, 166, 185),
                    countdown = true,
                )
            val client =
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("synthetic")
                            .body(
                                """{"data":{"userProfile":{"id":"upgrade-synthetic"}}}"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    }
                    .build()
            val account = RunnaSession(context, client)
            val db = openRecordingDatabase(context, "recordings.db")
            val uploads = openRunUploadDatabase(context, "run-uploads.db")
            val archive = RecordingArchive(RecordingFiles(context.filesDir), db)
            fun hash(file: File) =
                MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") {
                    "%02x".format(it)
                }
            val encrypted = File(context.noBackupFilesDir, "runna-session.enc")
            try {
                if (phase == "prepare") {
                    check(!account.hasSession()) { "Refusing to replace an existing account" }
                    check(!marker.exists()) { "Unfinished upgrade fixture exists" }
                    val now = System.currentTimeMillis() / 1000
                    val claims =
                        JSONObject()
                            .put("iss", RunnaContract.ISSUER)
                            .put("aud", RunnaContract.CLIENT)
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
                    account.acceptPhoneSession(
                        JSONObject()
                            .put("issuer", RunnaContract.ISSUER)
                            .put("clientId", RunnaContract.CLIENT)
                            .put("idToken", jwt)
                            .put("refreshToken", "synthetic-upgrade-refresh")
                    ) {
                        true
                    }
                    LocalSettings(context).write(settings)
                    val plan =
                        WorkoutPlan(
                            JSONObject(
                                """{"version":1,"title":"SYNTHETIC UPGRADE","workoutId":"upgrade-plan","steps":[{"title":"Tempo","seconds":20,"minSpeed":2.5,"maxSpeed":3.5}]}"""
                            )
                        )
                    val run = RunSession(1000, "SYNTHETIC UPGRADE", plan = plan)
                    for (i in 1..10) {
                        run.metrics(i * 3.0, 3.0)
                        run.location(1000L + i * 1000, 40.0 + i * .00001, -88.0, 100.0, 5.0)
                        run.hr(1000L + i * 1000, 145.0)
                    }
                    run.finish(11000)
                    archive.finish(RecordingJournal(run).capture(11000, 1.0, .9))
                    val queue =
                        RunUploadQueue(
                            UploadFiles(context.filesDir),
                            archive,
                            uploads.uploads(),
                            account,
                        )
                    val row = queue.enqueue(run.id)
                    // Durable uncertain-send state must survive without becoming a fresh queued
                    // POST.
                    assertEquals(
                        1,
                        uploads
                            .uploads()
                            .update(row.copy(phase = "checking", attempts = 2, checks = 3)),
                    )
                    val checkpoint = RunSession(20000, "SYNTHETIC INTERRUPTED UPGRADE")
                    checkpoint.metrics(12.0, 3.0)
                    archive.append(RecordingJournal(checkpoint).capture(24000, 1.0, .9))
                    marker.writeText(
                        JSONObject()
                            .put("token", token)
                            .put("id", run.id)
                            .put("checkpoint", checkpoint.id)
                            .put("encrypted", hash(encrypted))
                            .put("export", hash(File(context.filesDir, "outbox/${run.id}.json")))
                            .put("snapshot", row.sha256)
                            .toString()
                    )
                } else {
                    val expected = JSONObject(marker.readText())
                    assertEquals(token, expected.getString("token"))
                    assertEquals(settings, LocalSettings(context).read())
                    assertEquals(expected.getString("encrypted"), hash(encrypted))
                    assertEquals("upgrade-synthetic", account.uploadOwner())
                    val id = expected.getString("id")
                    val saved = db.recordings().run(id)!!
                    assertEquals("saved", saved.state)
                    assertEquals(30.0, saved.distance, 0.0)
                    assertEquals(10000L, saved.moving)
                    assertEquals(10, saved.pointCount)
                    assertEquals(10, db.recordings().samples(id, 0, -1, 128).size)
                    assertEquals(10, saved.heartCount)
                    assertEquals(10, db.recordings().samples(id, 1, -1, 128).size)
                    val target =
                        JSONObject(saved.biometrics)
                            .getJSONObject("reviewPlan")
                            .getJSONArray("sections")
                            .getJSONObject(0)
                    assertEquals(2.5, target.getDouble("slow"), 0.0)
                    assertEquals(3.5, target.getDouble("fast"), 0.0)
                    assertEquals(
                        expected.getString("export"),
                        hash(File(context.filesDir, "outbox/$id.json")),
                    )
                    val payload = JSONObject(File(context.filesDir, "outbox/$id.json").readText())
                    assertEquals("upgrade-plan", payload.getString("workoutId"))
                    val delivery = uploads.uploads().get(id)!!
                    assertEquals("checking", delivery.phase)
                    assertEquals(2, delivery.attempts)
                    assertEquals(3, delivery.checks)
                    assertEquals("upgrade-synthetic", delivery.subject)
                    assertEquals(
                        expected.getString("snapshot"),
                        hash(UploadFiles(context.filesDir).file(id)),
                    )
                    val interrupted = expected.getString("checkpoint")
                    if (args.getString("upgradeUiRecovered") == "true") {
                        assertEquals(
                            "Release UI recovered the original checkpoint",
                            "saved",
                            db.recordings().run(interrupted)!!.state,
                        )
                    } else {
                        assertEquals("recording", db.recordings().run(interrupted)!!.state)
                        archive.recover(interrupted)
                    }
                    assertEquals("saved", db.recordings().run(interrupted)!!.state)
                    assertEquals(12.0, db.recordings().run(interrupted)!!.distance, 0.0)
                    account.signOut()
                    marker.delete()
                }
            } finally {
                db.close()
                uploads.close()
                client.dispatcher.executorService.shutdown()
            }
        }
}
