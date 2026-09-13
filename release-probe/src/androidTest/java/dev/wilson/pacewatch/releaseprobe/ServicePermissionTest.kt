package dev.wilson.pacewatch.releaseprobe

import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Exercises Android's permission gate from an ordinary app UID on identified release targets. */
class ServicePermissionTest {
    @Test
    fun protectedServicesRejectIndependentAppBinding() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        val target = "dev.wilson.pacewatch"
        val app = pm.getApplicationInfo(target, 0)
        assertEquals(0, app.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        assertNotEquals(app.uid, Process.myUid())
        assertTrue(Process.myUid() >= 10000)
        val watch = pm.hasSystemFeature("android.hardware.type.watch")
        val services =
            mutableMapOf(
                "androidx.work.impl.background.systemjob.SystemJobService" to
                    "android.permission.BIND_JOB_SERVICE"
            )
        if (watch) {
            services["$target.platform.MusicAccessService"] =
                "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
            services["androidx.health.services.client.VersionApiService"] =
                "com.google.android.wearable.healthservices.permission.PASSIVE_DATA_BINDING"
        }
        val results = JSONArray()
        for ((name, permission) in services) {
            val component = ComponentName(target, name)
            val info = pm.getServiceInfo(component, 0)
            assertTrue(info.exported)
            assertEquals(permission, info.permission)
            assertEquals(
                PermissionInfo.PROTECTION_SIGNATURE,
                pm.getPermissionInfo(permission, 0).protection,
            )
            assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(permission))
            val connection =
                object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) = Unit

                    override fun onServiceDisconnected(name: ComponentName) = Unit
                }
            var bound = false
            var rejected = false
            try {
                bound =
                    context.bindService(
                        Intent(
                                when (name) {
                                    "$target.platform.MusicAccessService" ->
                                        "android.service.notification.NotificationListenerService"
                                    "androidx.health.services.client.VersionApiService" ->
                                        "hs.versionclient.BIND"
                                    else -> null
                                }
                            )
                            .setComponent(component),
                        connection,
                        Context.BIND_AUTO_CREATE,
                    )
            } catch (_: SecurityException) {
                rejected = true
            } finally {
                if (bound) context.unbindService(connection)
            }
            assertTrue("Android must reject binding to $name", rejected)
            results.put(
                JSONObject()
                    .put("component", name)
                    .put("permission", permission)
                    .put("securityException", rejected)
            )
        }
        val dump = "android.permission.DUMP"
        assertEquals(PermissionInfo.PROTECTION_SIGNATURE, pm.getPermissionInfo(dump, 0).protection)
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(dump))
        File(context.filesDir, "service-permissions.json")
            .writeText(
                JSONObject()
                    .put("watch", watch)
                    .put("callerUid", Process.myUid())
                    .put("targetUid", app.uid)
                    .put("services", results)
                    .put("dumpNotGranted", true)
                    .toString(2)
            )
    }
}
