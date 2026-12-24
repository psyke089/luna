package app.luna

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Year
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val downloadLock = Mutex()
internal class InvalidArchive : IOException("Invalid annual video")

private fun archiveSize(url: String): Long = request(url, "0-0") {
  val length = it.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
  if (length == null || length !in 1..1_000_000_000L) throw IOException("Unknown archive size")
  length
}

internal suspend fun saveArchive(
  url: String, target: File, length: Long, progress: (Long) -> Unit, validate: (File) -> Unit
) = withContext(Dispatchers.IO) {
  downloadLock.withLock {
    if (target.isFile) return@withLock
    val part = File(target.path + ".part")
    if (part.length() > length) part.delete()
    val start = part.length()
    val job = currentCoroutineContext().job
    if (start < length) {
      request(url, "$start-${length - 1}") { response ->
        check(response.getHeaderField("Content-Range") == "bytes $start-${length - 1}/$length")
        response.inputStream.use { input ->
          FileOutputStream(part, true).use { output ->
            val buffer = ByteArray(128 * 1024)
            var count = start
            while (count < length) {
              job.ensureActive()
              val n = input.read(buffer)
              if (n < 0) throw IOException("Incomplete archive")
              output.write(buffer, 0, n)
              count += n
              progress(count)
            }
          }
        }
      }
    }
    check(part.length() == length)
    validate(part)
    check(part.renameTo(target))
  }
}

@Composable
internal fun OfflineButton(nasa: Nasa, frame: Frame, series: Series, onChange: () -> Unit) {
  val target = nasa.pictures.archive(frame.year)
  var saved by remember(target) { mutableStateOf(target.isFile) }
  var show by remember { mutableStateOf(false) }
  IconButton(onClick = { show = true }) {
    Canvas(Modifier.size(21.dp).semantics { contentDescription = "Offline-Bilder ${frame.year}" }) {
      val w = size.width
      fun line(a: Float, b: Float, c: Float, d: Float) =
        drawLine(if (saved) gold else ink, Offset(a*w,b*w), Offset(c*w,d*w), 1.6.dp.toPx(), StrokeCap.Round)
      if (saved) {
        line(.13f,.5f,.4f,.77f)
        line(.4f,.77f,.9f,.2f)
      } else {
        line(.5f,.05f,.5f,.67f)
        line(.25f,.42f,.5f,.67f)
        line(.75f,.42f,.5f,.67f)
        line(.14f,.92f,.86f,.92f)
      }
    }
  }
  if (!show) return
  var size by remember { mutableLongStateOf(target.length()) }
  var received by remember { mutableLongStateOf(File(target.path + ".part").length()) }
  var loading by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  val partial = File(target.path + ".part")
  var attempt by remember { mutableIntStateOf(0) }
  val url = series.movie(frame.year)
  LaunchedEffect(attempt, loading) {
    error = null
    try {
      if (size == 0L) size = withContext(Dispatchers.IO) { archiveSize(url) }
      if (loading) {
        nasa.observation(frame, series)
        saveArchive(url, target, size, { received = it }) { nasa.pictures.validate(it, frame.year) }
        saved = true
        show = false
        onChange()
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      android.util.Log.w("Luna", "Archive ${frame.year}: $received of $size bytes", e)
      received = partial.length()
      error = when {
        e is InvalidArchive -> "Ungültige Jahresdatei"
        size > 0 && received == size -> "Jahresdatei konnte nicht geprüft oder gespeichert werden"
        else -> "Download fehlgeschlagen"
      }
    }
  }
  AlertDialog(
    containerColor = Color(0xFF1B1B1E),
    onDismissRequest = { show = false },
    title = { Text("Offline · ${frame.year}") },
    text = {
      Column {
        val hours = Year.of(frame.year).length() * 24
        val mb = if (size == 0L) "…" else "${size / 1_000_000} MB"
        Text("$hours Bilder  ·  4K  ·  $mb")
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        else if (loading) {
          Spacer(Modifier.height(16.dp))
          LinearProgressIndicator(progress = { received.toFloat() / size }, modifier = Modifier.fillMaxWidth())
          Text(if (received == size) "Datei wird geprüft …" else "${received * 100 / size} %")
        }
      }
    },
    confirmButton = {
      when {
        saved -> TextButton(onClick = {
          if (target.delete()) {
            saved = false
            show = false
          }
        }) { Text("Download löschen") }
        error != null -> Retry { attempt++ }
        !loading -> TextButton(onClick = { loading = true }, enabled = size > 0) {
          Text(if (received > 0) "Fortsetzen" else "Herunterladen")
        }
      }
    },
    dismissButton = {
      if (error != null && received > 0) {
        TextButton(onClick = {
          if (partial.delete()) {
            received = 0
            attempt++
          }
        }) { Text("Neu laden") }
      }
      TextButton(onClick = { show = false }) { Text(if (loading && error == null) "Pausieren" else "Schließen") }
    }
  )
}
