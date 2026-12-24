package app.luna

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal val gold = Color(0xFFE7CDA1)
internal val ink = Color(0xFFF3F0EA)
internal val muted = Color(0xFFA3A4AB)
private val dateText = DateTimeFormatter.ofPattern("d. MMMM uuuu", Locale.GERMANY)
private val timeText = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val nasa = Nasa(cacheDir, noBackupFilesDir)
    setContent {
      MaterialTheme(colorScheme = darkColorScheme(primary = gold, background = Color.Black, onBackground = ink)) {
        Surface(color = Color.Black, contentColor = ink, modifier = Modifier.fillMaxSize()) {
          Luna(nasa, lifecycle)
        }
      }
    }
  }
}

@Composable
private fun Luna(nasa: Nasa, lifecycle: Lifecycle) {
  var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
  var now by remember { mutableStateOf(Instant.now()) }
  val today = now.atZone(zone).toLocalDate()
  LaunchedEffect(lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        zone = ZoneId.systemDefault()
        now = Instant.now()
        delay(60_000 - System.currentTimeMillis() % 60_000)
      }
    }
  }
  var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
  val date = chosen?.let(LocalDate::ofEpochDay) ?: today
  var calendar by rememberSaveable { mutableStateOf(false) }
  var zoom by remember { mutableStateOf(false) }
  var retry by remember { mutableIntStateOf(0) }
  var series by remember { mutableStateOf<Map<Int, Series>?>(null) }
  var unavailable by remember { mutableStateOf(false) }
  val frame = if (today == date) Frame.atHour(now) else Frame.atNoon(date, zone)
  val source = series?.get(frame.year)
  var bitmap by remember(frame) { mutableStateOf<Bitmap?>(null) }
  var failed by remember(frame) { mutableStateOf(false) }
  val select: (LocalDate) -> Unit = {
    chosen = if (it == today) null else it.toEpochDay()
    calendar = false
  }
  LaunchedEffect(today, retry) {
    unavailable = false
    try {
      series = withContext(Dispatchers.IO) { nasa.catalog(today) }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      unavailable = true
    }
  }
  LaunchedEffect(frame, source, retry) {
    if (source == null || bitmap != null) return@LaunchedEffect
    failed = false
    delay(150)
    try {
      bitmap = nasa.pictures.load(frame, source)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      failed = true
    }
  }
  BackHandler(zoom || calendar) {
    if (zoom) zoom = false else calendar = false
  }
  if (zoom && bitmap != null) {
    Zoom(bitmap!!) { zoom = false }
    return
  }
  Column(
    Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally
  ) {
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
      Image(painterResource(R.drawable.ic_luna), null, Modifier.size(36.dp).clip(CircleShape))
      Text("LUNA", color = gold, letterSpacing = 4.sp, fontSize = 15.sp, modifier = Modifier.padding(start = 9.dp))
      Spacer(Modifier.weight(1f))
      if (date != today || calendar) TextButton(onClick = { select(today) }) { Text("Heute") }
      if (source != null && !calendar) key(frame.year) {
        OfflineButton(nasa, frame, source) {
          bitmap = null
          retry++
        }
      }
      IconButton(onClick = { calendar = !calendar }, enabled = series != null) {
        if (calendar) Text("×", fontSize = 28.sp, modifier = Modifier.semantics { contentDescription = "Schließen" }) else CalendarIcon()
      }
    }
    val catalog = series
    if (catalog == null) {
      Spacer(Modifier.height(160.dp))
      if (unavailable) Retry { retry++ } else Spinner()
    } else if (calendar) {
      Calendar(nasa, catalog, date, zone, select)
    } else {
      val first = LocalDate.of(catalog.keys.min(), 1, 1)
      val last = LocalDate.of(catalog.keys.max(), 12, 31)
      val hour = frame.instant.atZone(zone).format(timeText)
      Navigation("${date.format(dateText)}  ·  $hour", date > first, date < last,
        { select(date.minusDays(1)) }, { select(date.plusDays(1)) })
      var days by remember(date, zone) { mutableStateOf<Map<LocalDate, Moon>?>(null) }
      LaunchedEffect(date, zone, retry) {
        days = nasa.days((-1L..20L).map { date.plusDays(it) }, zone, catalog)
      }
      var live by remember(frame) { mutableStateOf<Moon?>(null) }
      LaunchedEffect(frame, source, retry) {
        if (source != null && date == today) {
          try {
            live = nasa.observation(frame, source)
          } catch (e: CancellationException) {
            throw e
          } catch (_: Exception) {
            live = null
          }
        }
      }
      val moon = if (today == date) live else days?.get(date)
      val photo = bitmap
      Box(Modifier.padding(vertical = 14.dp).widthIn(max = 370.dp).fillMaxWidth(.81f).aspectRatio(1f), contentAlignment = Alignment.Center) {
        when {
          photo != null -> Image(photo.asImageBitmap(), "Mond vergrößern", Modifier.fillMaxSize().clickable { zoom = true })
          source == null -> Text("Keine Bilder für ${frame.year}", color = muted)
          failed -> Retry { retry++ }
          else -> Spinner()
        }
      }
      val observations = days
      if (moon != null && observations != null && date in observations) {
        Text(observations.phaseOn(date).title, fontSize = 32.sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
          Metric("Beleuchtet", "%.1f %%".format(Locale.GERMANY, moon.light))
          Metric("Mondalter", "%.1f d".format(Locale.GERMANY, moon.age))
          Metric("Entfernung", "%,d km".format(Locale.GERMANY, moon.distance))
        }
        Upcoming(date, observations, select)
      } else if (days != null && !failed && source != null) Retry { retry++ }
      Text("NASA SVS  ·  Ernie Wright", color = muted, fontSize = 11.sp,
        modifier = Modifier.padding(vertical = 8.dp))
    }
  }
}

@Composable
private fun Metric(label: String, value: String) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, fontSize = 17.sp)
    Text(label, color = muted, fontSize = 12.sp)
  }
}

@Composable
internal fun Retry(action: () -> Unit) {
  TextButton(onClick = action) { Text("Erneut laden") }
}

@Composable
internal fun Spinner() {
  CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
}

@Composable
private fun CalendarIcon() {
  Canvas(Modifier.size(22.dp).semantics { contentDescription = "Mondkalender" }) {
    val w = size.width
    drawRoundRect(ink, Offset(.08f*w,.2f*w), Size(.84f*w,.72f*w),
      androidx.compose.ui.geometry.CornerRadius(.12f*w), Stroke(1.5.dp.toPx()))
    drawLine(ink, Offset(.08f*w,.43f*w), Offset(.92f*w,.43f*w), 1.5.dp.toPx())
    for (x in listOf(.3f, .7f)) drawLine(ink, Offset(x*w,.05f*w), Offset(x*w,.3f*w), 1.5.dp.toPx())
  }
}

@Composable
private fun Zoom(photo: Bitmap, close: () -> Unit) {
  var scale by remember { mutableFloatStateOf(1f) }
  var offset by remember { mutableStateOf(Offset.Zero) }
  Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
    Image(photo.asImageBitmap(), "Mond", Modifier.aspectRatio(1f).pointerInput(Unit) {
      detectTransformGestures { _, pan, zoom, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        val max = (scale - 1) * size.width / 2
        offset = Offset((offset.x + pan.x).coerceIn(-max, max), (offset.y + pan.y).coerceIn(-max, max))
      }
    }.graphicsLayer {
      scaleX = scale
      scaleY = scale
      translationX = offset.x
      translationY = offset.y
    })
    IconButton(onClick = close, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
      .background(Color.Black.copy(alpha = .65f), CircleShape)) {
      Text("×", fontSize = 28.sp, modifier = Modifier.semantics { contentDescription = "Schließen" })
    }
  }
}
