package dev.wilson.pacewatch

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunUploadQueueTest {
    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var root: File
    private lateinit var recorded: RecordingDatabase
    private lateinit var db: RunUploadDatabase
    private lateinit var client: OkHttpClient
    private lateinit var session: RunnaSession
    private lateinit var archive: RecordingArchive
    private lateinit var files: UploadFiles
    private lateinit var queue: RunUploadQueue
    private val owner = "20000000-0000-0000-0000-000000000002"
    private lateinit var id: String
    private lateinit var payload: JSONObject
    private lateinit var dbName: String
    @Volatile private var remote: JSONObject? = null
    @Volatile private var posts = 0
    @Volatile private var signs = 0
    private var expectedUpload: String? = null
    @Volatile private var postCode = 204
    @Volatile private var loseResponse = false
    private var postEntered: java.util.concurrent.CountDownLatch? = null
    private var postRelease: java.util.concurrent.CountDownLatch? = null

    private fun auth(subject: String = owner): JSONObject {
        val now = System.currentTimeMillis() / 1000
        val c =
            JSONObject()
                .put("iss", RunnaContract.ISSUER)
                .put("aud", RunnaContract.CLIENT)
                .put("token_use", "id")
                .put("sub", subject)
                .put("iat", now)
                .put("exp", now + 86400)
        val token =
            "header." +
                Base64.getUrlEncoder().withoutPadding().encodeToString(c.toString().toByteArray()) +
                ".signature"
        return JSONObject()
            .put("issuer", RunnaContract.ISSUER)
            .put("clientId", RunnaContract.CLIENT)
            .put("idToken", token)
            .put("refreshToken", "synthetic-refresh")
    }

    private fun signed(md5: String): JSONObject {
        val key = "$owner/$id.json"
        val policy =
            JSONObject()
                .put("expiration", Instant.now().plusSeconds(300).toString())
                .put(
                    "conditions",
                    JSONArray()
                        .put(JSONObject().put("key", key))
                        .put(JSONObject().put("Content-MD5", md5))
                        .put(JSONArray().put("content-length-range").put(0).put(52428800)),
                )
        val fields =
            linkedMapOf(
                "Content-MD5" to md5,
                "bucket" to "rb-activity-uploads-prod",
                "key" to key,
                "Policy" to Base64.getEncoder().encodeToString(policy.toString().toByteArray()),
                "X-Amz-Algorithm" to "AWS4-HMAC-SHA256",
                "X-Amz-Credential" to "synthetic-credential",
                "X-Amz-Date" to "synthetic-date",
                "X-Amz-Security-Token" to "synthetic-token",
                "X-Amz-Signature" to "synthetic-signature",
            )
        return JSONObject()
            .put("url", "https://${RunUploadContract.HOST}/")
            .put(
                "fields",
                JSONArray(fields.map { JSONObject().put("key", it.key).put("value", it.value) }),
            )
    }

    @Before
    fun setup() = runBlocking {
        Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
        id = UUID.randomUUID().toString()
        root = File(context.cacheDir, "upload-$id").apply { mkdirs() }
        dbName = "upload-test-$id.db"
        recorded = Room.inMemoryDatabaseBuilder(context, RecordingDatabase::class.java).build()
        db = openRunUploadDatabase(context, dbName)
        val store = RecordingFiles(root)
        archive = RecordingArchive(store, recorded)
        files = UploadFiles(root)
        val start = System.currentTimeMillis() - 10000
        payload =
            JSONObject()
                .put("workoutId", "")
                .put("syncStrava", false)
                .put(
                    "workout",
                    JSONObject()
                        .put("id", id)
                        .put("workoutId", "")
                        .put("name", "Synthetic upload test")
                        .put("type", "RUN")
                        .put("syncStrava", false)
                        .put(
                            "summary",
                            JSONObject()
                                .put("startTimestamp", start)
                                .put("endTimestamp", start + 5000)
                                .put("movingTime", 5000)
                                .put("distance", 10.0)
                                .put("averageSpeed", 2.0),
                        ),
                )
        store.save(SerializedRecording(id, true, payload.toString(), "{}"))
        client =
            OkHttpClient.Builder()
                .retryOnConnectionFailure(false)
                .addInterceptor { chain ->
                    val request = chain.request()
                    val buffer = okio.Buffer()
                    request.body!!.writeTo(buffer)
                    val text = buffer.readUtf8()
                    val body =
                        if (request.url.host == RunUploadContract.HOST) {
                            posts++
                            assertNull(request.header("Authorization"))
                            assertTrue(
                                request.body!!.contentType().toString().contains("boundary=")
                            )
                            assertTrue(text.contains("filename=\"$id.json\""))
                            assertTrue(text.contains(expectedUpload ?: payload.toString()))
                            assertTrue(text.indexOf("name=\"key\"") < text.indexOf("name=\"file\""))
                            postEntered?.countDown()
                            postRelease?.let {
                                check(it.await(10, java.util.concurrent.TimeUnit.SECONDS))
                            }
                            if (loseResponse) throw IOException("synthetic lost response")
                            ""
                        } else {
                            val query = JSONObject(text).optString("query")
                            when {
                                query.contains("PaceActivityReceipt") ->
                                    JSONObject()
                                        .put(
                                            "data",
                                            JSONObject()
                                                .put("getActivity", remote ?: JSONObject.NULL),
                                        )
                                        .toString()
                                query.contains("PaceWatchUploadSign") -> {
                                    signs++
                                    val md5 =
                                        JSONObject(text)
                                            .getJSONObject("variables")
                                            .getJSONObject("input")
                                            .getString("md5Hash")
                                    assertEquals(
                                        Base64.getEncoder()
                                            .encodeToString(
                                                java.security.MessageDigest.getInstance("MD5")
                                                    .digest(files.file(id).readBytes())
                                            ),
                                        md5,
                                    )
                                    JSONObject()
                                        .put(
                                            "data",
                                            JSONObject()
                                                .put("generateWorkoutSignedUploadUrl", signed(md5)),
                                        )
                                        .toString()
                                }
                                else -> """{"data":{"userProfile":{"id":"synthetic-account"}}}"""
                            }
                        }
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(if (request.url.host == RunUploadContract.HOST) postCode else 200)
                        .message("test")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
        session = RunnaSession(context, client)
        session.signOut()
        session.acceptPhoneSession(auth()) { true }
        queue = RunUploadQueue(files, archive, db.uploads(), session, RunUploadTransport(client))
    }

    @After
    fun cleanup() = runBlocking {
        if (::session.isInitialized) session.signOut()
        if (::client.isInitialized) client.dispatcher.executorService.shutdown()
        if (::db.isInitialized) db.close()
        if (::recorded.isInitialized) recorded.close()
        if (::dbName.isInitialized) context.deleteDatabase(dbName)
        if (::root.isInitialized) root.deleteRecursively()
    }

    private fun legacySource(gain: Double = Double.MAX_VALUE): File {
        val workout = payload.getJSONObject("workout")
        workout
            .getJSONObject("summary")
            .put("minElevation", 100)
            .put("maxElevation", Int.MAX_VALUE)
            .put("totalElevationGain", gain)
        workout.put(
            "waypoints",
            JSONArray()
                .put(
                    JSONObject()
                        .put("latitude", 40.0)
                        .put("longitude", -88.0)
                        .put("elevation", 100.0)
                )
                .put(
                    JSONObject()
                        .put("latitude", 40.00001)
                        .put("longitude", -88.0)
                        .put("elevation", Double.MAX_VALUE)
                ),
        )
        workout.put("privateNote", "Keep 2147483647 and elevation in this note")
        workout.put("plannedWorkoutMetadata", JSONObject().put("elevation", Double.MAX_VALUE))
        return File(root, "outbox/$id.json").also { it.writeText(payload.toString()) }
    }

    @Test
    fun legacyAltitudeSnapshotPreservesSourceAndHashesTheCorrectedBytes() {
        val source = legacySource()
        val original = source.readBytes()
        val snapshot = files.snapshot(id) {}
        val bytes = files.file(id).readBytes()
        val workout = JSONObject(String(bytes, Charsets.UTF_8)).getJSONObject("workout")
        assertFalse(workout.getJSONArray("waypoints").getJSONObject(1).has("elevation"))
        assertEquals(
            100.0,
            workout.getJSONArray("waypoints").getJSONObject(0).getDouble("elevation"),
            0.0,
        )
        assertEquals(100, workout.getJSONObject("summary").getInt("minElevation"))
        assertFalse(workout.getJSONObject("summary").has("maxElevation"))
        assertFalse(workout.getJSONObject("summary").has("totalElevationGain"))
        assertEquals(
            Double.MAX_VALUE,
            workout.getJSONObject("plannedWorkoutMetadata").getDouble("elevation"),
            0.0,
        )
        assertEquals("Keep 2147483647 and elevation in this note", workout.getString("privateNote"))
        assertArrayEquals(original, source.readBytes())
        assertEquals(bytes.size.toLong(), snapshot.size)
        assertEquals(
            Base64.getEncoder()
                .encodeToString(java.security.MessageDigest.getInstance("MD5").digest(bytes)),
            snapshot.md5,
        )
        files.verify(id, snapshot.sha256, snapshot.size) {}
        assertEquals(0, signs)
        assertEquals(0, posts)
    }

    @Test
    fun validSnapshotRemainsByteIdenticalAndExistingQueueSnapshotIsNotReplaced() = runBlocking {
        payload.put("unrelated", JSONObject().put("elevation", Double.MAX_VALUE))
        val source = File(root, "outbox/$id.json").also { it.writeText(payload.toString()) }
        val original = source.readBytes()
        val first = queue.enqueue(id)
        assertArrayEquals(original, files.file(id).readBytes())
        legacySource()
        val second = queue.enqueue(id)
        assertEquals(first.sha256, second.sha256)
        assertArrayEquals(original, files.file(id).readBytes())
    }

    @Test
    fun separatelyRetainedNativeGainIncludingZeroSurvivesLegacyRepair() {
        for (gain in listOf(0.0, 12.0)) {
            legacySource(gain)
            File(root, "metrics/$id.json").apply {
                parentFile!!.mkdirs()
                writeText(JSONObject().put("nativeElevationGainMeters", gain).toString())
            }
            files.snapshot(id) {}
            val summary =
                JSONObject(files.file(id).readText())
                    .getJSONObject("workout")
                    .getJSONObject("summary")
            assertEquals(gain, summary.getDouble("totalElevationGain"), 0.0)
            assertFalse(summary.has("maxElevation"))
        }
    }

    @Test
    fun cancelledNormalizationPreservesPublishedSnapshotAndAllowsRetry() {
        files.snapshot(id) {}
        val published = files.file(id).readBytes()
        val source = legacySource()
        val original = source.readBytes()
        val normalized = File(root, "uploads/$id.json.tmp.normalized")
        try {
            files.snapshot(id) {
                if (normalized.exists()) throw CancellationException("during normalization")
            }
            fail("Expected cancellation in normalization")
        } catch (_: CancellationException) {}
        assertArrayEquals(published, files.file(id).readBytes())
        assertArrayEquals(original, source.readBytes())
        assertFalse(normalized.exists())
        assertFalse(File(root, "uploads/$id.json.tmp").exists())
        val retry = files.snapshot(id) {}
        files.verify(id, retry.sha256, retry.size) {}
        assertFalse(published.contentEquals(files.file(id).readBytes()))
        assertArrayEquals(original, source.readBytes())
    }

    @Test
    fun legacyQueueSignsAndPostsCorrectedBytesWithoutChangingSource() = runBlocking {
        val source = legacySource()
        val original = source.readBytes()
        val row = queue.enqueue(id)
        expectedUpload = files.file(id).readText()
        val corrected = JSONObject(expectedUpload!!).getJSONObject("workout")
        assertFalse(corrected.getJSONArray("waypoints").getJSONObject(1).has("elevation"))
        assertFalse(corrected.getJSONObject("summary").has("totalElevationGain"))
        files.verify(id, row.sha256, row.size) {}
        queue.process(id)
        assertEquals(1, signs)
        assertEquals(1, posts)
        assertEquals("checking", queue.status(id)!!.phase)
        assertArrayEquals(original, source.readBytes())
    }

    @Test
    fun normalizationLimitFailurePreservesSourceAndPublishedSnapshot() {
        files.snapshot(id) {}
        val published = files.file(id).readBytes()
        val source = legacySource()
        payload.getJSONObject("workout").put("privateNote", "x".repeat(16385))
        source.writeText(payload.toString())
        val original = source.readBytes()
        try {
            files.snapshot(id) {}
            fail("Expected oversized normalization string to fail")
        } catch (expected: IllegalArgumentException) {
            assertEquals("String exceeds normalization limit", expected.message)
        }
        assertArrayEquals(original, source.readBytes())
        assertArrayEquals(published, files.file(id).readBytes())
        assertFalse(File(root, "uploads/$id.json.tmp").exists())
        assertFalse(File(root, "uploads/$id.json.tmp.normalized").exists())
        assertEquals(0, signs)
        assertEquals(0, posts)
    }

    @Test
    fun unmatchedNativeGainIsNotInventedDuringLegacyRepair() {
        legacySource(12.0)
        File(root, "metrics/$id.json").apply {
            parentFile!!.mkdirs()
            writeText("{\"nativeElevationGainMeters\": 15.0}")
        }
        files.snapshot(id) {}
        assertFalse(
            JSONObject(files.file(id).readText())
                .getJSONObject("workout")
                .getJSONObject("summary")
                .has("totalElevationGain")
        )
    }

    @Test
    fun inspectingALargeSkippedFieldRemainsCancellable() = runBlocking {
        val source = File(root, "outbox/$id.json")
        payload.put("padding", "x".repeat(100000))
        source.writeText(payload.toString())
        var reads = 0
        try {
            files.inspect(source, id) {
                if (++reads == 3) throw CancellationException("synthetic cancellation")
            }
            fail("Expected cancellation during parsing")
        } catch (_: CancellationException) {
            assertEquals(3, reads)
        }
        assertTrue(source.exists())
        assertEquals(0, posts)
    }

    @Test
    fun ledgerWriteFailureAfterPostKeepsAmbiguousStateAcrossReopen() = runBlocking {
        queue.enqueue(id)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_delivery_update BEFORE UPDATE ON run_uploads WHEN OLD.phase='uploading' BEGIN SELECT RAISE(ABORT,'synthetic storage failure'); END"
        )
        try {
            queue.process(id)
            fail("Expected ledger write failure")
        } catch (_: android.database.sqlite.SQLiteException) {}
        assertEquals(1, posts)
        assertEquals("uploading", queue.status(id)!!.phase)
        assertTrue(files.file(id).exists())
        db.close()
        db = openRunUploadDatabase(context, dbName)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_delivery_update")
        queue = RunUploadQueue(files, archive, db.uploads(), session, RunUploadTransport(client))
        queue.retry(id)
        coroutineScope { List(8) { async { queue.process(id) } }.awaitAll() }
        assertEquals("Concurrent checks must not resend", 1, posts)
        assertEquals("checking", queue.status(id)!!.phase)
        remote = payload.getJSONObject("workout")
        assertFalse(queue.process(id))
        assertEquals("confirmed", queue.status(id)!!.phase)
        assertEquals(1, posts)
        assertTrue(File(root, "outbox/$id.json").exists())
    }

    @Test
    fun seededRetriesReopensAndAccountLossNeverRepeatAnUncertainPost() = runBlocking {
        queue.enqueue(id)
        val original = File(root, "outbox/$id.json").readBytes()
        loseResponse = true
        queue.process(id)
        assertEquals(1, posts)
        val random = kotlin.random.Random(74823)
        repeat(64) { event ->
            when (random.nextInt(4)) {
                0 -> queue.retry(id)
                1 -> {
                    db.close()
                    db = openRunUploadDatabase(context, dbName)
                    queue =
                        RunUploadQueue(
                            files,
                            archive,
                            db.uploads(),
                            session,
                            RunUploadTransport(client),
                        )
                }
                2 -> {
                    session.signOut()
                    assertFalse(queue.process(id))
                    session.acceptPhoneSession(auth()) { true }
                }
                else -> queue.process(id)
            }
            assertEquals("seed=74823 event=$event duplicate POST", 1, posts)
            assertArrayEquals(original, File(root, "outbox/$id.json").readBytes())
            assertNotEquals("confirmed", queue.status(id)!!.phase)
        }
        remote = payload.getJSONObject("workout")
        queue.retry(id)
        assertFalse(queue.process(id))
        assertEquals("confirmed", queue.status(id)!!.phase)
        assertEquals(1, posts)
        assertArrayEquals(original, File(root, "outbox/$id.json").readBytes())
    }

    @Test
    fun freezesExactlyOnceAndLedgerSurvivesDatabaseReopen() = runBlocking {
        val first = queue.enqueue(id)
        val frozen = files.file(id).readBytes()
        File(root, "outbox/$id.json").writeText("changed after enqueue")
        assertEquals(first.sha256, queue.enqueue(id).sha256)
        assertArrayEquals(frozen, files.file(id).readBytes())
        db.close()
        db = openRunUploadDatabase(context, dbName)
        assertEquals(first, db.uploads().get(id))
        db.openHelper.readableDatabase.query("PRAGMA synchronous").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
        }
        assertEquals(0, posts)
    }

    @Test
    fun uploadIsNotConfirmedUntilMatchingActivityAppears() = runBlocking {
        queue.enqueue(id)
        assertTrue(queue.process(id))
        assertEquals(1, posts)
        assertEquals("checking", queue.status(id)!!.phase)
        assertTrue(queue.process(id))
        assertEquals(1, posts)
        remote = payload.getJSONObject("workout")
        assertFalse(queue.process(id))
        assertEquals("confirmed", queue.status(id)!!.phase)
        assertFalse(files.file(id).exists())
        assertTrue(File(root, "outbox/$id.json").exists())
        assertFalse(queue.process(id))
        assertEquals(1, posts)
    }

    @Test
    fun lostResponseOnlyChecksReceiptAndNeverAutomaticallyResends() = runBlocking {
        queue.enqueue(id)
        loseResponse = true
        assertTrue(queue.process(id))
        assertEquals("checking", queue.status(id)!!.phase)
        repeat(3) { queue.process(id) }
        assertEquals(1, posts)
        assertEquals(1, signs)
        remote = payload.getJSONObject("workout")
        assertFalse(queue.process(id))
        assertEquals("confirmed", queue.status(id)!!.phase)
    }

    @Test
    fun cancellationDuringPostSurvivesReopenAndExplicitRetryStillOnlyChecks() = runBlocking {
        queue.enqueue(id)
        postEntered = java.util.concurrent.CountDownLatch(1)
        postRelease = java.util.concurrent.CountDownLatch(1)
        val running = async { queue.process(id) }
        try {
            assertTrue(
                withContext(Dispatchers.IO) {
                    postEntered!!.await(5, java.util.concurrent.TimeUnit.SECONDS)
                }
            )
            running.cancelAndJoin()
            assertEquals("uploading", queue.status(id)!!.phase)
        } finally {
            postRelease!!.countDown()
            running.cancelAndJoin()
        }
        db.close()
        db = openRunUploadDatabase(context, dbName)
        queue = RunUploadQueue(files, archive, db.uploads(), session, RunUploadTransport(client))
        queue.retry(id)
        assertTrue(queue.process(id))
        assertEquals("checking", queue.status(id)!!.phase)
        repeat(11) { queue.process(id) }
        assertFalse(queue.process(id))
        assertEquals(1, posts)
        queue.retry(id)
        assertTrue(queue.process(id))
        assertEquals(1, posts)
        remote = payload.getJSONObject("workout")
        assertFalse(queue.process(id))
        assertEquals("confirmed", queue.status(id)!!.phase)
    }

    @Test
    fun definitelyRejectedSigningIsRenewedForTheSameBytes() = runBlocking {
        queue.enqueue(id)
        postCode = 403
        assertTrue(queue.process(id))
        assertEquals("queued", queue.status(id)!!.phase)
        postCode = 204
        assertTrue(queue.process(id))
        assertEquals(2, signs)
        assertEquals(2, posts)
        assertEquals("checking", queue.status(id)!!.phase)
    }

    @Test
    fun accountChangesAndExistingIdentityConflictsPreventUpload() = runBlocking {
        queue.enqueue(id)
        session.signOut()
        assertFalse(queue.process(id))
        assertEquals("AUTH", queue.status(id)!!.problem)
        session.acceptPhoneSession(auth("30000000-0000-0000-0000-000000000003")) { true }
        assertFalse(queue.process(id))
        assertEquals(0, posts)
        session.acceptPhoneSession(auth()) { true }
        remote =
            JSONObject(payload.getJSONObject("workout").toString())
                .put("workoutId", "different-plan")
        assertFalse(queue.process(id))
        assertEquals("CONFLICT", queue.status(id)!!.problem)
        assertEquals(0, posts)
    }

    @Test
    fun corruptedCopyAndCancellationKeepOriginalAndPreventSending() = runBlocking {
        queue.enqueue(id)
        files.file(id).writeText("corrupted")
        assertFalse(queue.process(id))
        assertEquals("failed", queue.status(id)!!.phase)
        assertEquals(0, posts)
        queue.cancel(id)
        assertEquals("cancelled", queue.status(id)!!.phase)
        assertFalse(queue.process(id))
        assertTrue(File(root, "outbox/$id.json").exists())
        assertFalse(files.file(id).exists())
    }

    @Test
    fun stravaOptInCannotSneakThroughAConflictingEnvelopeFlag() = runBlocking {
        payload.getJSONObject("workout").put("syncStrava", true)
        File(root, "outbox/$id.json").writeText(payload.toString())
        try {
            queue.enqueue(id)
            fail("Accepted external sharing flag")
        } catch (_: IllegalArgumentException) {}
        assertNull(queue.status(id))
        assertEquals(0, posts)
    }
}
