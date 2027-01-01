package io.github.l0gic0l.filefold.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import coil3.video.VideoFrameDecoder
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.FileTypes
import java.io.File

/** The pictures that stand for files which are not pictures themselves: a PDF's first page, a song's album cover and a book's cover. */
object Covers {
    private const val LARGEST = 1024

    /** Makes the image loader draw thumbnails of videos, PDFs, music and books as well as of pictures. Once for the whole app. */
    fun install() = SingletonImageLoader.setSafe(::loader)

    fun loader(context: Context): ImageLoader = ImageLoader.Builder(context).components {
        add(CoverDecoder.Factory)
        add(VideoFrameDecoder.Factory())
    }.build()

    /** The first page, [width] pixels wide. Throws for a PDF with a password or a broken one. */
    fun firstPage(file: File, width: Int): Bitmap? =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { from ->
            PdfRenderer(from).use { pdf ->
                if (pdf.pageCount == 0) return null
                pdf.openPage(0).use { page ->
                    // A till receipt can be a page many times as long as it is wide. Its top is enough.
                    val (w, h) = pageSize(page.width, page.height, width)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)
                        page.render(it, null, android.graphics.Matrix().apply { setScale(w.toFloat() / page.width, w.toFloat() / page.width) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }

    internal fun pageSize(pageWidth: Int, pageHeight: Int, width: Int): Pair<Int, Int> {
        val w = width.coerceIn(1, LARGEST)
        return w to (w.toLong() * pageHeight / pageWidth.coerceAtLeast(1)).coerceIn(1, w * 3L).toInt()
    }

    /** The picture inside a song, about [width] pixels wide, or null if it has none. */
    fun album(file: File, width: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val bytes = try {
            retriever.setDataSource(file.path)
            retriever.embeddedPicture
        } finally {
            retriever.release()
        } ?: return null
        return picture(bytes, width)
    }

    /** The cover of an e-book or a comic, about [width] pixels wide, or null if it has none. */
    fun book(file: File, width: Int): Bitmap? = BookCover.read(file)?.let { picture(it, width) }

    private fun picture(bytes: ByteArray, width: Int): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        val options = BitmapFactory.Options().apply { inSampleSize = sample(minOf(size.outWidth, size.outHeight), width.coerceIn(1, LARGEST)) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** How many times smaller a picture of [from] pixels can be read and still fill [to]. */
    internal fun sample(from: Int, to: Int): Int {
        var n = 1
        while (from / (n * 2) >= to) n *= 2
        return n
    }
}

private class CoverDecoder(private val file: File, private val options: Options, private val draw: (File, Int) -> Bitmap?) : Decoder {
    override suspend fun decode(): DecodeResult {
        val width = maxOf(options.size.width.pxOrElse { 512 }, options.size.height.pxOrElse { 512 })
        // No cover is not worth a word: the file keeps its icon.
        val bitmap = draw(file, width) ?: error("No cover")
        return DecodeResult(bitmap.asImage(), isSampled = true)
    }

    object Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val file = result.source.fileOrNull()?.toFile() ?: return null
            return when (FileTypes.kindOf(file.name)) {
                FileKind.PDF -> CoverDecoder(file, options, Covers::firstPage)
                FileKind.AUDIO -> CoverDecoder(file, options, Covers::album)
                FileKind.EBOOK -> if (FileTypes.hasThumbnail(file.name, FileKind.EBOOK)) CoverDecoder(file, options, Covers::book) else null
                else -> null
            }
        }
    }
}
