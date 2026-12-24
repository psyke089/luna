package app.luna

import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DIAL = "https://science.nasa.gov/specials/apps/dial-a-moon/"
private const val ASSETS = "https://assets.science.nasa.gov/content/dam/science/cds/svs/"

data class Series(val data: String, val frames: String) {
  fun movie(year: Int) = ASSETS + frames.substringBefore("/frames/") + "/phases_${year}_plain_2160p30.mp4"
  fun preview(number: Int) = ASSETS + frames + "/_jcr_content/items/moon.${number.toString().padStart(4, '0')}.jpg"
}

fun readManifest(bytes: ByteArray): Map<Int, Series> =
  JsonParser.parseString(bytes.decodeToString()).asJsonObject["years"].asJsonObject.entrySet().associate {
    val year = it.value.asJsonObject
    val north = year["images"].asJsonObject["north"].asJsonObject
    it.key.toInt() to Series(DIAL + year["data"].asString, north["frameSetPath"].asString)
  }.also { require(it.isNotEmpty()) }

fun <T> request(url: String, range: String? = null, read: (HttpURLConnection) -> T): T {
  val connection = URL(url).openConnection() as HttpURLConnection
  try {
    connection.connectTimeout = 8_000
    connection.readTimeout = 12_000
    connection.setRequestProperty("Accept-Encoding", "identity")
    if (range != null) connection.setRequestProperty("Range", "bytes=$range")
    val expected = if (range != null) 206 else 200
    if (connection.responseCode != expected) throw IOException("NASA HTTP ${connection.responseCode}")
    return read(connection)
  } finally {
    connection.disconnect()
  }
}

fun download(url: String): ByteArray = request(url) { response ->
  response.inputStream.use { input ->
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
      val count = input.read(buffer)
      if (count == -1) break
      if (output.size() + count > 4_000_000) throw IOException("NASA response too large")
      output.write(buffer, 0, count)
    }
    output.toByteArray()
  }
}

/** Decode before publishing a file, so an interrupted download never becomes a cache hit. */
class DiskCache(private val dir: File, private val limit: Long) {
  fun <T : Any> get(key: String, decode: (ByteArray) -> T, fetch: () -> ByteArray): T {
    val target = File(dir, key)
    if (target.isFile) {
      try {
        val value = decode(target.readBytes())
        target.setLastModified(System.currentTimeMillis())
        return value
      } catch (_: Exception) {
        target.delete()
      }
    }
    val bytes = fetch()
    val value = decode(bytes)
    try {
      dir.mkdirs()
      val part = File.createTempFile("luna", ".part", dir)
      try {
        part.writeBytes(bytes)
        if (!part.renameTo(target)) throw IOException("Cache rename failed")
      } finally {
        part.delete()
      }
      val files = dir.listFiles()?.filter { it.isFile && it.extension != "part" }.orEmpty()
      var total = files.sumOf { it.length() }
      for (file in files.sortedBy { it.lastModified() }) {
        if (total <= limit) break
        val length = file.length()
        if (file.delete()) total -= length
      }
    } catch (_: IOException) {
      // A full cache must not prevent displaying a valid download.
    }
    return value
  }
}

class Nasa(cacheDir: File, private val storage: File) {
  private val data = DiskCache(File(storage, "ephemeris"), Long.MAX_VALUE)
  private val years = linkedMapOf<Int, List<Moon>>()
  private var catalog = emptyMap<Int, Series>()
  private var lastChecked: LocalDate? = null
  val pictures = MoonImages(File(cacheDir, "moon"), storage)

  @Synchronized
  fun catalog(today: LocalDate): Map<Int, Series> {
    if (catalog.isEmpty() || lastChecked != today) {
      // Refresh monthly to pick up the next annual release. Preserve the last working copy offline.
      val file = File(storage, "series.json")
      val previous = runCatching { readManifest(file.readBytes()) }.getOrNull()
      if (previous != null && System.currentTimeMillis() - file.lastModified() < 30L * 86400000 &&
        today.year in previous) {
        catalog = previous
      } else {
        try {
          val bytes = download(DIAL + "jsons/manifest.json")
          catalog = readManifest(bytes)
          val part = File(storage, "series.part")
          part.writeBytes(bytes)
          part.renameTo(file)
        } catch (e: Exception) {
          if (catalog.isEmpty()) catalog = previous ?: throw e
        }
      }
    }
    lastChecked = today
    return catalog
  }

  @Synchronized
  private fun year(number: Int, series: Series): List<Moon> = years.getOrPut(number) {
    val rows = data.get("$number.json", { readYear(number, it) }) { download(series.data) }
    if (years.size >= 3) years.remove(years.keys.first())
    rows
  }

  suspend fun observation(frame: Frame, series: Series): Moon = withContext(Dispatchers.IO) {
    year(frame.year, series)[frame.number - 1]
  }

  suspend fun days(dates: List<LocalDate>, zone: ZoneId, series: Map<Int, Series>): Map<LocalDate, Moon> =
    withContext(Dispatchers.IO) {
      val result = mutableMapOf<LocalDate, Moon>()
      for ((year, group) in dates.groupBy { Frame.atNoon(it, zone).year }) {
        val source = series[year] ?: continue
        val rows = try {
          year(year, source)
        } catch (e: CancellationException) {
          throw e
        } catch (_: Exception) {
          continue
        }
        for (day in group) result[day] = rows[Frame.atNoon(day, zone).number - 1]
      }
      result
    }
}
