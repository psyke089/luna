package app.luna

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MoonTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun currentFrameSwitchesOnTheHourAtYearBoundary() {
    assertEquals(Frame(2026, 8760), Frame.atHour(Instant.parse("2026-12-31T23:59:59Z")))
    assertEquals(Frame(2027, 1), Frame.atHour(Instant.parse("2027-01-01T00:00:00Z")))
  }

  @Test fun utcFrameUsesLocalNoonAndIncludesLeapDay() {
    val berlin = ZoneId.of("Europe/Berlin")
    assertEquals(Frame(2026, 12), Frame.atNoon(LocalDate.of(2026, 1, 1), berlin))
    assertEquals(Frame(2024, 60 * 24 + 12), Frame.atNoon(LocalDate.of(2024, 3, 1), berlin))
    assertEquals(Frame(2026, 180 * 24 + 11), Frame.atNoon(LocalDate.of(2026, 6, 30), berlin))
    assertEquals(Frame(2024, 8783), Frame.atNoon(LocalDate.of(2025, 1, 1), ZoneId.of("Pacific/Kiritimati")))
  }

  @Test fun principalPhasesUseNearestObservationOnce() {
    val start = LocalDate.of(2026, 12, 23)
    val days = listOf(98.0, 99.8, 99.8, 97.0).mapIndexed { i, value ->
      start.plusDays(i.toLong()) to Moon(value, 14.0 + i, 365000, i == 0)
    }.toMap()
    assertEquals(Phase.FULL, days.phaseOn(start.plusDays(1)))
    assertEquals(Phase.WANING_GIBBOUS, days.phaseOn(start.plusDays(2)))
  }

  @Test fun newYearFromManifestNeedsNoCodeChange() {
    val json = """{"years":{"2030":{"data":"jsons/example.json","images":{"north":{
      "frameSetPath":"a000000/a005600/a005691/frames/730x730_1x1_30p.jpg"}}}}}"""
    val series = readManifest(json.toByteArray()).getValue(2030)
    assertTrue(series.movie(2030).endsWith("/a005691/phases_2030_plain_2160p30.mp4"))
    assertTrue(series.preview(42).endsWith("/_jcr_content/items/moon.0042.jpg"))
  }

  @Test fun incompleteYearIsRejected() {
    assertThrows(IllegalArgumentException::class.java) { readYear(2026, "[]".toByteArray()) }
  }

  @Test fun cacheSurvivesRestartAndReplacesCorruption() {
    val dir = folder.newFolder()
    fun decode(bytes: ByteArray) = bytes.decodeToString().also { require(it == "ok") }
    val cache = DiskCache(dir, 100)
    cache.get("a", ::decode) { "ok".toByteArray() }
    assertEquals("ok", DiskCache(dir, 100).get("a", ::decode) { error("Offline") })
    File(dir, "a").writeText("broken")
    assertEquals("ok", cache.get("a", ::decode) { "ok".toByteArray() })
    assertThrows(IllegalArgumentException::class.java) {
      cache.get("b", ::decode) { "invalid".toByteArray() }
    }
    assertFalse(File(dir, "b").exists())
  }

  @Test fun leastRecentlyUsedFileIsEvicted() {
    val dir = folder.newFolder()
    val cache = DiskCache(dir, 4)
    fun load(key: String) = cache.get(key, { it }) { byteArrayOf(1, 2) }
    load("a")
    load("b")
    File(dir, "a").setLastModified(1000)
    File(dir, "b").setLastModified(2000)
    load("a")
    load("c")
    assertEquals(setOf("a", "c"), dir.list()!!.toSet())
  }
}
