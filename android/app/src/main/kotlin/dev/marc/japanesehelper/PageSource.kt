package dev.marc.japanesehelper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import androidx.exifinterface.media.ExifInterface
import dev.marc.japanesehelper.core.archive.ArchiveException
import dev.marc.japanesehelper.core.archive.NaturalOrder
import dev.marc.japanesehelper.core.archive.PageNames
import dev.marc.japanesehelper.core.archive.ZipArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream

/** Une suite de pages : images sélectionnées ou archive CBZ. */
interface PageSource {
    val pageCount: Int
    suspend fun load(index: Int): Bitmap
    fun close() {}

    companion object {
        /** Taille maximale du grand côté : assez pour l'OCR, raisonnable en mémoire. */
        const val MAX_SIDE = 2560

        suspend fun open(context: Context, uris: List<Uri>): PageSource = withContext(Dispatchers.IO) {
            val first = uris.first()
            if (uris.size == 1 && isArchive(context, first)) {
                ArchiveSource.open(context, first, displayName(context, first))
            } else {
                ImagesSource(context, uris.map { it to displayName(context, it) }.sortedWith(compareBy(NaturalOrder) { it.second }).map { it.first })
            }
        }

        /** D'après le contenu : le nom transmis par l'autre appli n'a pas toujours d'extension. */
        private fun isArchive(context: Context, uri: Uri): Boolean {
            val start = ByteArray(4)
            context.contentResolver.openInputStream(uri)!!.use { input ->
                var n = 0
                while (n < start.size) {
                    val read = input.read(start, n, start.size - n)
                    if (read < 0) break
                    n += read
                }
            }
            return ZipArchive.looksLikeArchive(start) || displayName(context, uri).lowercase().let { it.endsWith(".cbz") || it.endsWith(".zip") }
        }

        private fun displayName(context: Context, uri: Uri): String =
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: uri.lastPathSegment.orEmpty()
    }
}

private class ImagesSource(private val context: Context, private val uris: List<Uri>) : PageSource {
    override val pageCount = uris.size

    override suspend fun load(index: Int) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        decode({ resolver.openInputStream(uris[index])!! })
    }
}

/** Pages photographiées avec la caméra, dans l'ordre de prise. */
class CapturedPages(val files: List<File>) : PageSource {
    override val pageCount = files.size

    override suspend fun load(index: Int) = withContext(Dispatchers.IO) {
        decode({ files[index].inputStream() })
    }
}

/** Archive CBZ ou ZIP. */
class ArchiveSource private constructor(
    private val zip: ZipArchive,
    val name: String,
    val size: Long,
    val uri: Uri,
    private val release: () -> Unit,
) : PageSource {
    private val pages = PageNames.pagesOf(zip)
    override val pageCount = pages.size

    override suspend fun load(index: Int) = withContext(Dispatchers.IO) {
        // Décompressée une seule fois, alors que le décodage relit l'image deux ou trois fois
        val bytes = zip.read(pages[index])
        decode({ bytes.inputStream() })
    }

    override fun close() = release()

    companion object {
        private const val COPY_PREFIX = "archive"

        /**
         * Lit l'archive là où elle est : ouverture immédiate, même pour plusieurs centaines de Mo.
         * Copie dans le cache seulement si l'appli d'origine n'offre pas d'accès aléatoire
         * (certains stockages en ligne).
         */
        fun open(context: Context, uri: Uri, name: String): ArchiveSource {
            val direct = context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(name)
            if (isSeekable(direct)) {
                val stream = ParcelFileDescriptor.AutoCloseInputStream(direct)
                return create(stream, name, uri) { stream.close() }
            }
            direct.close()

            val copy = File.createTempFile(COPY_PREFIX, ".cbz", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
                val stream = copy.inputStream()
                return create(stream, name, uri) {
                    stream.close()
                    copy.delete()
                }
            } catch (e: Throwable) {
                copy.delete()
                throw e
            }
        }

        private fun create(stream: FileInputStream, name: String, uri: Uri, release: () -> Unit): ArchiveSource {
            try {
                val channel = stream.channel
                val source = ArchiveSource(ZipArchive(channel), name, channel.size(), uri, release)
                if (source.pageCount == 0) throw ArchiveException(ArchiveException.Reason.NO_IMAGES)
                // Toutes les pages d'une archive protégée le sont : le dire dès l'ouverture
                if (source.pages.first().isEncrypted) throw ArchiveException(ArchiveException.Reason.ENCRYPTED)
                return source
            } catch (e: Throwable) {
                release()
                throw e
            }
        }

        private fun isSeekable(fd: ParcelFileDescriptor): Boolean =
            fd.statSize > 0 && runCatching { Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_SET) }.isSuccess

        /** Copies laissées par une séance interrompue (et par les versions 1.0 : current.cbz). */
        fun clearCopies(context: Context) {
            context.cacheDir.listFiles()
                ?.filter { it.extension == "cbz" && (it.name.startsWith(COPY_PREFIX) || it.name == "current.cbz") }
                ?.forEach { it.delete() }
        }
    }
}

/** Décode avec un grand côté d'au plus MAX_SIDE, puis applique la rotation EXIF. */
private fun decode(open: () -> InputStream): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PageSource.MAX_SIDE) sample *= 2

    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = open().use { BitmapFactory.decodeStream(it, null, options) }
        ?: error("Image illisible")

    // Les photos de l'appareil sont souvent enregistrées couchées avec un tag EXIF
    val orientation = runCatching {
        open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    val scale = PageSource.MAX_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)
    if (scale < 1f) matrix.postScale(scale, scale)
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
    }
    if (matrix.isIdentity) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
