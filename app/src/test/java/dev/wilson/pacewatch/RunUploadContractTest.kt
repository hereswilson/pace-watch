package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import java.time.Instant
import java.util.Base64
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class RunUploadContractTest {
    private val id = "10000000-0000-0000-0000-000000000001"
    private val subject = "20000000-0000-0000-0000-000000000002"
    private val md5 = Base64.getEncoder().encodeToString(ByteArray(16))

    private fun signed(
        host: String = "rb-activity-uploads-prod.s3.eu-west-1.amazonaws.com",
        digest: String = md5,
        expiry: Long = 2000,
    ): JSONObject {
        val key = "$subject/$id.json"
        val policy =
            JSONObject()
                .put("expiration", Instant.ofEpochSecond(expiry).toString())
                .put(
                    "conditions",
                    JSONArray()
                        .put(JSONObject().put("key", key))
                        .put(JSONObject().put("Content-MD5", digest))
                        .put(JSONArray().put("content-length-range").put(0).put(52428800)),
                )
        val values =
            linkedMapOf(
                "Content-MD5" to digest,
                "bucket" to "rb-activity-uploads-prod",
                "key" to key,
                "Policy" to Base64.getEncoder().encodeToString(policy.toString().toByteArray()),
                "X-Amz-Algorithm" to "AWS4-HMAC-SHA256",
                "X-Amz-Credential" to "private-credential",
                "X-Amz-Date" to "private-date",
                "X-Amz-Security-Token" to "private-token",
                "X-Amz-Signature" to "private-signature",
            )
        return JSONObject()
            .put("url", "https://$host/")
            .put(
                "fields",
                JSONArray(values.map { JSONObject().put("key", it.key).put("value", it.value) }),
            )
    }

    @Test
    fun signedFormRequiresExpectedDestinationChecksumAndUnexpiredPolicy() {
        val form = RunUploadContract.form(signed(), id, subject, md5, 1000, 1000)
        assertEquals(9, form.fields.size)
        assertFalse(form.toString().contains("private"))
        for (value in
            listOf(
                signed(host = "example.com"),
                signed(digest = "wrong"),
                signed(expiry = 999),
                signed().put("url", "http://rb-activity-uploads-prod.s3.eu-west-1.amazonaws.com/"),
            )) {
            try {
                RunUploadContract.form(value, id, subject, md5, 1000, 1000)
                fail("Accepted invalid signing form")
            } catch (_: IllegalArgumentException) {}
        }
    }

    @Test
    fun duplicateFieldsAndReservedFileFieldAreRejected() {
        for (key in listOf("key", "file")) {
            val value = signed()
            value.getJSONArray("fields").put(JSONObject().put("key", key).put("value", "extra"))
            try {
                RunUploadContract.form(value, id, subject, md5, 1000, 1000)
                fail("Accepted ambiguous form")
            } catch (_: IllegalArgumentException) {}
        }
    }

    @Test
    fun activityReceiptMustMatchIdentityPlannedRunAndSummary() {
        val expected = UploadIdentity(id, "plan", 1234, 5000, 1000.0)
        fun activity() =
            JSONObject()
                .put("id", id)
                .put("workoutId", "plan")
                .put(
                    "summary",
                    JSONObject()
                        .put("startTimestamp", 1234)
                        .put("movingTime", 5000)
                        .put("distance", 1000.0),
                )
        assertTrue(
            RunUploadContract.receipt(
                JSONObject().put("data", JSONObject().put("getActivity", activity())),
                expected,
            )
        )
        assertFalse(
            RunUploadContract.receipt(
                JSONObject().put("data", JSONObject().put("getActivity", JSONObject.NULL)),
                expected,
            )
        )
        for (value in
            listOf(
                activity().put("id", subject),
                activity().put("workoutId", "other"),
                activity().apply { getJSONObject("summary").put("movingTime", 5) },
            )) {
            try {
                RunUploadContract.receipt(
                    JSONObject().put("data", JSONObject().put("getActivity", value)),
                    expected,
                )
                fail("Accepted unrelated activity")
            } catch (_: IllegalArgumentException) {}
        }
        try {
            RunUploadContract.receipt(
                JSONObject().put("errors", JSONArray().put(JSONObject())),
                expected,
            )
            fail("Treated API error as absence")
        } catch (_: IllegalStateException) {}
    }
}
