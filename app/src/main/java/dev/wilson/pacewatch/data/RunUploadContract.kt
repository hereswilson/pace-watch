package dev.wilson.pacewatch.data

import java.net.URI
import java.time.Instant
import java.util.Base64
import kotlin.math.abs
import org.json.JSONObject

internal data class UploadIdentity(
    val id: String,
    val workoutId: String,
    val start: Long,
    val moving: Long,
    val distance: Double,
)

internal class SignedRunForm(val url: String, val fields: Map<String, String>) {
    override fun toString() = "SignedRunForm(redacted)"
}

internal object RunUploadContract {
    const val HOST = "rb-activity-uploads-prod.s3.eu-west-1.amazonaws.com"
    const val SIGN =
        "mutation PaceWatchUploadSign(\$input:GenerateWorkoutUploadPresignedURLInput!){generateWorkoutSignedUploadUrl(input:\$input){url fields{key value}}}"
    const val RECEIPT =
        "query PaceActivityReceipt(\$id:String!){getActivity(id:\$id,mergeDuplicates:false){id workoutId summary{distance movingTime startTimestamp}}}"

    fun form(
        data: JSONObject,
        id: String,
        subject: String,
        md5: String,
        size: Long,
        nowSeconds: Long,
    ): SignedRunForm {
        val url = data.getString("url")
        val uri = URI(url)
        require(
            uri.scheme == "https" &&
                uri.host == HOST &&
                uri.port in listOf(-1, 443) &&
                uri.rawPath == "/" &&
                uri.rawQuery == null &&
                uri.rawUserInfo == null &&
                uri.rawFragment == null
        )
        val rows = data.getJSONArray("fields")
        require(rows.length() in 1..24)
        val fields = linkedMapOf<String, String>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val key = row.get("key") as? String ?: error("Invalid signing field")
            val value = row.get("value") as? String ?: error("Invalid signing value")
            require(
                key.matches(Regex("[A-Za-z0-9-]{1,80}")) &&
                    !key.equals("file", true) &&
                    !fields.containsKey(key) &&
                    value.length in 1..32768
            )
            fields[key] = value
        }
        require(
            fields["Content-MD5"] == md5 &&
                fields["bucket"] == "rb-activity-uploads-prod" &&
                fields["X-Amz-Algorithm"] == "AWS4-HMAC-SHA256"
        )
        require(
            listOf("X-Amz-Credential", "X-Amz-Date", "X-Amz-Security-Token", "X-Amz-Signature")
                .all { !fields[it].isNullOrBlank() }
        )
        val key = requireNotNull(fields["key"])
        require(key.contains(subject) && key.endsWith("/$id.json"))
        val policy =
            JSONObject(
                String(Base64.getDecoder().decode(requireNotNull(fields["Policy"])), Charsets.UTF_8)
            )
        require(Instant.parse(policy.getString("expiration")).epochSecond > nowSeconds + 10)
        val conditions = policy.getJSONArray("conditions")
        var keyBound = false
        var md5Bound = false
        var sizeBound = false
        for (i in 0 until conditions.length()) when (val condition = conditions.get(i)) {
            is JSONObject -> {
                if (condition.has("key")) {
                    require(condition.getString("key") == key)
                    keyBound = true
                }
                if (condition.has("Content-MD5")) {
                    require(condition.getString("Content-MD5") == md5)
                    md5Bound = true
                }
            }
            is org.json.JSONArray ->
                if (condition.optString(0) == "content-length-range") {
                    require(
                        condition.length() == 3 &&
                            size in condition.getLong(1)..condition.getLong(2)
                    )
                    sizeBound = true
                }
        }
        require(keyBound && md5Bound && sizeBound)
        return SignedRunForm(url, fields)
    }

    fun receipt(body: JSONObject, expected: UploadIdentity): Boolean {
        check(!body.has("errors")) { "Could not check activity" }
        val data = body.getJSONObject("data")
        require(data.has("getActivity"))
        if (data.isNull("getActivity")) return false
        val activity = data.getJSONObject("getActivity")
        val summary = activity.getJSONObject("summary")
        require(
            activity.getString("id") == expected.id &&
                activity.optString("workoutId").let { if (it == "null") "" else it } ==
                    expected.workoutId
        )
        require(
            summary.getLong("startTimestamp") == expected.start &&
                summary.getLong("movingTime") == expected.moving
        )
        require(abs(summary.getDouble("distance") - expected.distance) <= 0.001)
        return true
    }
}
