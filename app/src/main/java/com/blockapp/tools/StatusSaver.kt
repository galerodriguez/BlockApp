package com.blockapp.tools

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Size
import androidx.documentfile.provider.DocumentFile
import com.blockapp.data.Prefs

/**
 * Guarda los estados de WhatsApp que ya se vieron. WhatsApp los deja un tiempo en
 * la carpeta «.Statuses»; Android pide permitir el acceso a esa carpeta una vez.
 */
object StatusSaver {
    enum class Source(val label: String, val pkg: String, val path: String, val legacyPath: String) {
        WHATSAPP(
            "WhatsApp", "com.whatsapp",
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            "WhatsApp/Media/.Statuses"
        ),
        BUSINESS(
            "WhatsApp Business", "com.whatsapp.w4b",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            "WhatsApp Business/Media/.Statuses"
        );
    }

    data class Item(val uri: Uri, val name: String, val isVideo: Boolean, val modified: Long)

    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif")
    private val VIDEO_EXT = setOf("mp4", "3gp", "mkv", "webm")

    /** Carpeta que se sugiere al abrir el selector de Android. */
    fun initialUri(s: Source): Uri {
        val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) s.path else s.legacyPath
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")
    }

    fun tree(s: Source): Uri? = Prefs.statusTree(s.name)?.let { Uri.parse(it) }

    fun saveTree(context: Context, s: Source, uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
        Prefs.setStatusTree(s.name, uri.toString())
    }

    fun forget(s: Source) = Prefs.setStatusTree(s.name, null)

    /** Lista los estados (lo más nuevo primero). Bloqueante. null = sin acceso a la carpeta. */
    fun list(context: Context, tree: Uri): List<Item>? = try {
        val dir = DocumentFile.fromTreeUri(context, tree)
        if (dir == null || !dir.canRead()) null
        else dir.listFiles()
            .filter { it.isFile }
            .mapNotNull { f ->
                val name = f.name ?: return@mapNotNull null
                val ext = name.substringAfterLast('.', "").lowercase()
                when (ext) {
                    in IMAGE_EXT -> Item(f.uri, name, false, f.lastModified())
                    in VIDEO_EXT -> Item(f.uri, name, true, f.lastModified())
                    else -> null
                }
            }
            .sortedByDescending { it.modified }
    } catch (_: Exception) {
        null
    }

    /** Miniatura para la cuadrícula. Bloqueante. */
    fun thumbnail(context: Context, item: Item, sizePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                return context.contentResolver.loadThumbnail(item.uri, Size(sizePx, sizePx), null)
            } catch (_: Exception) {
            }
        }
        return try {
            if (item.isVideo) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, item.uri)
                    r.getFrameAtTime(0)?.let { Bitmap.createScaledBitmap(it, sizePx, sizePx * it.height / maxOf(1, it.width), true) }
                } finally {
                    r.release()
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Copia el estado a la galería (Imágenes/BlockApp o Películas/BlockApp). Bloqueante. */
    fun save(context: Context, item: Item): Boolean {
        val resolver = context.contentResolver
        val ext = item.name.substringAfterLast('.', if (item.isVideo) "mp4" else "jpg").lowercase()
        val mime = when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "3gp" -> "video/3gpp"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp4" -> "video/mp4"
            else -> "image/jpeg"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "estado_${System.currentTimeMillis()}.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    if (item.isVideo) "Movies/BlockApp" else "Pictures/BlockApp"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val collection = if (item.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val dest = try {
            resolver.insert(collection, values)
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            resolver.openInputStream(item.uri)?.use { input ->
                resolver.openOutputStream(dest)?.use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("sin datos")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(dest, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            true
        } catch (_: Exception) {
            try { resolver.delete(dest, null, null) } catch (_: Exception) {}
            false
        }
    }
}
