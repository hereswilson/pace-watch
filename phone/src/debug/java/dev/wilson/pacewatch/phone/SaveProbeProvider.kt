package dev.wilson.pacewatch.phone

import android.content.*
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** Private debug-only document destination used by instrumentation. */
class SaveProbeProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        require(uri.path == "/export")
        return ParcelFileDescriptor.open(
            File(context!!.cacheDir, "saved-probe"),
            ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_TRUNCATE or
                ParcelFileDescriptor.MODE_WRITE_ONLY,
        )
    }

    override fun getType(uri: Uri) = "application/octet-stream"

    override fun query(
        uri: Uri,
        p: Array<out String>?,
        s: String?,
        a: Array<out String>?,
        o: String?,
    ): android.database.Cursor? = null

    override fun insert(uri: Uri, v: ContentValues?): Uri? = null

    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
