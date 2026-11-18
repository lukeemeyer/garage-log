package app.garagelog.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Copies picked files into the app's private storage and opens them again. */
object DocumentStore {

    data class Imported(val fileName: String, val mimeType: String)

    fun authority(context: Context) = context.packageName + ".files"

    /** Blocking: call off the main thread. */
    fun importFile(context: Context, source: Uri, docsDir: File): Imported {
        val resolver = context.contentResolver
        val mime = resolver.getType(source) ?: "application/octet-stream"
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: displayName(context, source)?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() && it.length <= 5 }
            ?: "bin"
        val name = "${UUID.randomUUID()}.$ext"
        val target = File(docsDir.apply { mkdirs() }, name)
        val input = resolver.openInputStream(source) ?: throw IllegalStateException("Could not read the file")
        input.use { inp -> target.outputStream().use { out -> inp.copyTo(out) } }
        return Imported(name, mime)
    }

    fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** A fresh file in the cache for the camera to write into. */
    fun newCameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    fun clearCameraCache(context: Context) {
        File(context.cacheDir, "camera").listFiles()?.forEach { it.delete() }
    }

    fun open(context: Context, docsDir: File, doc: Document) {
        val file = File(docsDir, doc.fileName)
        if (!file.exists()) {
            Toast.makeText(context, "File is missing", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, doc.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app on this phone can open this file type", Toast.LENGTH_LONG).show()
        }
    }
}
