package app.luna

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.time.Year
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Android seeks to the MP4 index and the keyframe preceding the requested hour. */
private class Movie(private val url: String) : MediaDataSource() {
  private val blocks = mutableMapOf<Long, ByteArray>()
  private var length = -1L
  private val blockSize = 512 * 1024L

  private fun block(start: Long): ByteArray = blocks.getOrPut(start) {
    if (blocks.size >= 24) throw IOException("4K request exceeded 12 MiB")
    request(url, "$start-${start + blockSize - 1}") { response ->
      val range = response.getHeaderField("Content-Range") ?: throw IOException("No byte range")
      if (!range.startsWith("bytes $start-")) throw IOException("Wrong byte range")
      length = range.substringAfter('/').toLong()
      val bytes = ByteArray(minOf(blockSize, length - start).toInt())
      DataInputStream(response.inputStream).use { it.readFully(bytes) }
      bytes
    }
  }

  @Synchronized
  override fun getSize(): Long {
    if (length < 0) block(0)
    return length
  }

  @Synchronized
  override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
    if (size == 0) return 0
    if (position < 0 || position >= getSize()) return -1
    val start = position / blockSize * blockSize
    val bytes = block(start)
    val index = (position - start).toInt()
    val count = minOf(size, bytes.size - index)
    bytes.copyInto(buffer, offset, index, index + count)
    return count
  }

  override fun close() = blocks.clear()
}

class MoonImages(directory: File, private val storage: File) {
  private val disk = DiskCache(directory, 128L * 1024 * 1024)
  private val lock = Mutex()

  fun archive(year: Int) = File(storage, "$year.mp4")

  suspend fun load(frame: Frame, series: Series): Bitmap = withContext(Dispatchers.IO) {
    lock.withLock {
      val file = archive(frame.year)
      if (file.isFile) {
        try {
          return@withLock decode(frame.number - 1) { it.setDataSource(file.path) }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          android.util.Log.w("Luna", "Cannot decode local frame $frame, trying cache", e)
        }
      }
      disk.get("${frame.year}-${frame.number}.jpg", { bytes ->
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Invalid image")
      }) {
        try {
          extract(series.movie(frame.year), frame.number - 1)
        } catch (_: Exception) {
          // Older phones may lack a 4K decoder. NASA also provides a square JPEG.
          download(series.preview(frame.number))
        }
      }
    }
  }

  // Checking the video index requires no 4K decoder and works for temporary .part files.
  fun validate(file: File, year: Int) {
    val reader = MediaMetadataRetriever()
    try {
      FileInputStream(file).use { reader.setDataSource(it.fd) }
      val hours = Year.of(year).length() * 24
      val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
      val expected = hours * 1000L / 30
      if (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes" ||
        duration == null || duration !in (expected - 1000)..(expected + 1000)) {
        throw InvalidArchive()
      }
    } finally {
      reader.release()
    }
  }

  private fun decode(index: Int, source: (MediaMetadataRetriever) -> Unit): Bitmap {
    val decoder = MediaMetadataRetriever()
    val frame = try {
      source(decoder)
      if (Build.VERSION.SDK_INT >= 28) {
        decoder.getFrameAtIndex(index)
      } else {
        decoder.getFrameAtTime(index * 1_000_000L / 30, MediaMetadataRetriever.OPTION_CLOSEST)
      }
    } finally {
      decoder.release()
    } ?: throw IOException("Missing frame")
    val side = frame.height
    val square = Bitmap.createBitmap(frame, (frame.width - side) / 2, 0, side, side)
    if (frame !== square) frame.recycle()
    return square
  }

  private fun extract(url: String, index: Int): ByteArray {
    val square = decode(index) { it.setDataSource(Movie(url)) }
    return try {
      val output = ByteArrayOutputStream()
      check(square.compress(Bitmap.CompressFormat.JPEG, 96, output))
      output.toByteArray()
    } finally {
      square.recycle()
    }
  }
}
