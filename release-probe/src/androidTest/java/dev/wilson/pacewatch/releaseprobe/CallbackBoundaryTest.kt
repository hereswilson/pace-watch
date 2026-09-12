package dev.wilson.pacewatch.releaseprobe

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Real cross-UID Binder call; no dependency on production classes or the Wearable SDK. */
class CallbackBoundaryTest {
    @Test
    fun untrustedDataCallbackIsRejectedByCallerUid() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(!context.packageManager.hasSystemFeature("android.hardware.type.watch")) {
            "Phone callback probe requires the phone emulator"
        }
        val target = "dev.wilson.pacewatch"
        val component = ComponentName(target, "$target.phone.platform.BackupListener")
        val service = context.packageManager.getServiceInfo(component, 0)
        assertTrue(service.exported)
        assertEquals(0, service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        val caller = Process.myUid()
        assertTrue(caller >= 10000)
        assertNotEquals(service.applicationInfo.uid, caller)
        assertNotEquals(2000, caller)
        fun shell(command: String) =
            instrumentation.uiAutomation.executeShellCommand(command).use {
                ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim()
            }
        val connected = CompletableFuture<IBinder>()
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    connected.complete(binder)
                }

                override fun onServiceDisconnected(name: ComponentName) {}

                override fun onNullBinding(name: ComponentName) {
                    connected.completeExceptionally(
                        IllegalStateException("Listener returned null binding")
                    )
                }
            }
        val intent =
            Intent("com.google.android.gms.wearable.DATA_CHANGED")
                .setComponent(component)
                .setData(Uri.parse("wear://probe/pace-backup/v1/offer/"))
        assertTrue(context.bindService(intent, connection, Context.BIND_AUTO_CREATE))
        try {
            val binder = connected.get(20, TimeUnit.SECONDS)
            val descriptor = "com.google.android.gms.wearable.internal.IWearableListener"
            assertEquals(descriptor, binder.interfaceDescriptor)
            assertNull(binder.queryLocalInterface(descriptor))
            val pid = shell("pidof $target")
            assertTrue(pid.matches(Regex("[1-9][0-9]*")))
            val rejection = "Caller is not GooglePlayServices; caller UID: $caller"
            fun rejections() =
                shell("logcat -d -v brief --pid=$pid -s WearableLS:E '*:S'")
                    .lineSequence()
                    .filter { it.contains(rejection) }
                    .toList()
            val before = rejections().size
            repeat(2) {
                val parcel = Parcel.obtain()
                try {
                    parcel.writeInterfaceToken(descriptor)
                    // Pinned wearable 20.0.1 transaction 1: nullable DataHolder. A valid empty
                    // SafeParcelable reaches the caller guard; null fails before that guard.
                    parcel.writeInt(1)
                    parcel.writeInt(0xffff4f45.toInt())
                    parcel.writeInt(0)
                    val start = parcel.dataPosition()
                    fun field(id: Int, write: () -> Unit) {
                        parcel.writeInt(0xffff0000.toInt() or id)
                        parcel.writeInt(0)
                        val value = parcel.dataPosition()
                        write()
                        val end = parcel.dataPosition()
                        parcel.setDataPosition(value - 4)
                        parcel.writeInt(end - value)
                        parcel.setDataPosition(end)
                    }
                    field(1) { parcel.writeStringArray(emptyArray()) }
                    field(2) { parcel.writeInt(0) } // Empty typed CursorWindow array.
                    parcel.writeInt((4 shl 16) or 3)
                    parcel.writeInt(0) // Status.
                    parcel.writeInt((4 shl 16) or 1000)
                    parcel.writeInt(1) // SafeParcelable version.
                    val end = parcel.dataPosition()
                    parcel.setDataPosition(start - 4)
                    parcel.writeInt(end - start)
                    parcel.setDataPosition(end)
                    assertTrue(binder.transact(1, parcel, null, IBinder.FLAG_ONEWAY))
                } finally {
                    parcel.recycle()
                }
            }
            val deadline = SystemClock.elapsedRealtime() + 10000
            while (rejections().size < before + 2 && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(100)
            }
            assertEquals(
                "Two parsed callbacks must reach the UID rejection",
                before + 2,
                rejections().size,
            )
            assertEquals(pid, shell("pidof $target"))
            assertTrue(binder.pingBinder())
            File(context.filesDir, "callback-boundary.json")
                .writeText(
                    JSONObject()
                        .put("callerUid", caller)
                        .put("targetUid", service.applicationInfo.uid)
                        .put("targetPid", pid)
                        .put("rejectedCallbacks", 2)
                        .put("remoteBinder", true)
                        .put("sameTargetProcessAlive", true)
                        .put(
                            "scope",
                            "Empty data-change parcels rejected by the SDK UID guard; no live Data Layer event, backup contents or account operation",
                        )
                        .toString()
                )
        } finally {
            context.unbindService(connection)
        }
    }
}
