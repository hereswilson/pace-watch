package dev.wilson.pacewatch

import dev.wilson.pacewatch.platform.heartRatePermission
import org.junit.Assert.assertEquals
import org.junit.Test

class HeartRatePermissionTest {
    @Test
    fun olderWatchesKeepBodySensorPermission() {
        for (api in listOf(30, 33, 35)) assertEquals(
            "API $api",
            "android.permission.BODY_SENSORS",
            heartRatePermission(api),
        )
    }

    @Test
    fun api36AndNewerRequestGranularHeartRatePermission() {
        for (api in listOf(36, 37)) assertEquals(
            "API $api",
            "android.permission.health.READ_HEART_RATE",
            heartRatePermission(api),
        )
    }
}
