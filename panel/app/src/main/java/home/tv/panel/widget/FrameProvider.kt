package home.tv.panel.widget

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import home.tv.panel.render.FrameStore
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands the launcher the PNGs the widget's image views point at. Frames are too large for a widget's binder
 * transaction as bitmaps; as URIs the launcher decodes only the one on screen. Each read also tells the app the
 * panel is being looked at, which is what paces the refreshes ([Refresher]).
 */
class FrameProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("frames are read only")
        val context = context ?: throw FileNotFoundException("no context yet")
        val file = file(FrameStore(Refresher.framesDir(context)), uri)
        Refresher.request(context)
        if (!file.isFile) throw FileNotFoundException("no ${file.name} yet")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun file(store: FrameStore, uri: Uri): File {
        val segments = uri.pathSegments
        val index = segments.getOrNull(1)?.toIntOrNull()
        return when {
            segments.firstOrNull() == DEPARTURES -> store.departures()
            segments.firstOrNull() == PanelService.FRAMES && index != null -> store.frame(index)
            segments.firstOrNull() == PanelService.NEWS && index != null -> store.page(index)
            else -> throw FileNotFoundException("no frame at $uri")
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, arguments: Array<out String>?, order: String?): Cursor? =
        throw UnsupportedOperationException("frames are files only")

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, arguments: Array<out String>?): Int =
        throw UnsupportedOperationException("read only")

    override fun delete(uri: Uri, selection: String?, arguments: Array<out String>?): Int = throw UnsupportedOperationException("read only")

    companion object {
        const val AUTHORITY = "home.tv.panel.frames"
        private const val DEPARTURES = "departures"

        /** [version] only changes the URI, so the launcher's image view loads the new picture instead of keeping its own. */
        fun uri(kind: String, index: Int, version: Long): Uri = Uri.parse("content://$AUTHORITY/$kind/$index?v=$version")

        fun departuresUri(version: Long): Uri = Uri.parse("content://$AUTHORITY/$DEPARTURES?v=$version")
    }
}
