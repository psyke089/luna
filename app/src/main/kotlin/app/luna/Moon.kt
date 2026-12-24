package app.luna

import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** NASA's first frame is January 1 at 00:00 UT, numbered 0001. */
data class Frame(val year: Int, val number: Int) {
  val instant: Instant get() = Year.of(year).atDay(1).atStartOfDay()
    .plusHours(number - 1L).toInstant(ZoneOffset.UTC)

  companion object {
    fun atHour(time: Instant): Frame {
      val utc = time.atZone(ZoneOffset.UTC)
      return Frame(utc.year, (utc.dayOfYear - 1) * 24 + utc.hour + 1)
    }

    fun atNoon(date: LocalDate, zone: ZoneId): Frame {
      val utc = date.atTime(12, 0).atZone(zone).withZoneSameInstant(ZoneOffset.UTC)
      return atHour(utc.plusMinutes(30).toInstant())
    }
  }
}

enum class Phase(val title: String) {
  NEW("Neumond"), WAXING_CRESCENT("Zunehmende Sichel"), FIRST_QUARTER("Erstes Viertel"),
  WAXING_GIBBOUS("Zunehmender Mond"), FULL("Vollmond"), WANING_GIBBOUS("Abnehmender Mond"),
  LAST_QUARTER("Letztes Viertel"), WANING_CRESCENT("Abnehmende Sichel")
}

data class Moon(val light: Double, val age: Double, val distance: Int, val waxing: Boolean)

// Assign each principal phase to the closest daily observation. Break ties in favor of the earlier day.
fun Map<LocalDate, Moon>.phaseOn(date: LocalDate): Phase {
  val moon = getValue(date)
  fun closest(target: Double): Boolean {
    val delta = kotlin.math.abs(moon.light - target)
    val before = get(date.minusDays(1))?.light ?: return false
    val after = get(date.plusDays(1))?.light ?: return false
    return delta < kotlin.math.abs(before - target) && delta <= kotlin.math.abs(after - target)
  }
  return when {
    closest(0.0) -> Phase.NEW
    closest(100.0) -> Phase.FULL
    closest(50.0) -> if (moon.waxing) Phase.FIRST_QUARTER else Phase.LAST_QUARTER
    moon.light < 50 -> if (moon.waxing) Phase.WAXING_CRESCENT else Phase.WANING_CRESCENT
    moon.waxing -> Phase.WAXING_GIBBOUS
    else -> Phase.WANING_GIBBOUS
  }
}

private val nasaTime = DateTimeFormatter.ofPattern("dd MMM uuuu HH:mm 'UT'", Locale.US)

/** Read one row at a time. Some NASA files include the next year's first hour. */
fun readYear(year: Int, bytes: ByteArray): List<Moon> {
  val start = Year.of(year).atDay(1).atStartOfDay()
  val hours = Year.of(year).length() * 24
  val result = ArrayList<Moon>(hours)
  JsonReader(bytes.inputStream().reader()).use { reader ->
    reader.beginArray()
    while (reader.hasNext() && result.size < hours) {
      val row = JsonParser.parseReader(reader).asJsonObject
      if (result.size % 24 == 0) {
        require(row["time"].asString == start.plusHours(result.size.toLong()).format(nasaTime))
      }
      val angle = row["subsolar"].asJsonObject["lon"].asDouble - row["subearth"].asJsonObject["lon"].asDouble
      val moon = Moon(row["phase"].asDouble, row["age"].asDouble, row["distance"].asInt,
        (angle + 360) % 360 < 180)
      require(moon.light in 0.0..100.0 && moon.age in 0.0..31.0 && moon.distance > 0)
      result.add(moon)
    }
  }
  require(result.size == hours)
  return result
}
