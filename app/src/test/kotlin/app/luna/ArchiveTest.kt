package app.luna

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun failedFinalCheckKeepsAllBytesAndRetryNeedsNoNetwork() {
    val file = File(folder.root, "2027.mp4")
    val part = File(file.path + ".part")
    part.writeText("abcdef")
    val offline = "http://127.0.0.1:1/movie"
    assertThrows(InvalidArchive::class.java) {
      runBlocking {
        saveArchive(offline, file, 6, { fail() }) { throw InvalidArchive() }
      }
    }
    assertFalse(file.exists())
    assertEquals("abcdef", part.readText())
    runBlocking {
      saveArchive(offline, file, 6, { fail() }) { assertEquals("abcdef", it.readText()) }
    }
    assertFalse(part.exists())
    assertEquals("abcdef", file.readText())
  }

  @Test fun interruptedDownloadResumesAndPublishesOnlyAfterValidation() {
    val file = File(folder.root, "2026.mp4")
    val partial = File(file.path + ".part")
    partial.writeText("abc")
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/movie") { exchange ->
      if (exchange.requestHeaders.getFirst("Range") != "bytes=3-5") {
        exchange.sendResponseHeaders(400, -1)
      } else {
        exchange.responseHeaders.add("Content-Range", "bytes 3-5/6")
        exchange.sendResponseHeaders(206, 3)
        exchange.responseBody.use { it.write("def".toByteArray()) }
      }
      exchange.close()
    }
    server.start()
    try {
      runBlocking {
        saveArchive("http://127.0.0.1:${server.address.port}/movie", file, 6, {}) {
          assertFalse(file.exists())
          assertEquals("abcdef", it.readText())
        }
      }
      assertFalse(partial.exists())
      assertEquals("abcdef", file.readText())
    } finally {
      server.stop(0)
    }
  }
}
