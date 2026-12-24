package app.luna

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.sqrt

private val monthText = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.GERMANY)
private val shortDate = DateTimeFormatter.ofPattern("EEE, d. MMM", Locale.GERMANY)

@Composable
internal fun Navigation(label: String, previous: Boolean, next: Boolean, back: () -> Unit, forward: () -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween) {
    IconButton(onClick = back, enabled = previous, modifier = Modifier.semantics { contentDescription = "Zurück" }) {
      Text("‹", fontSize = 29.sp)
    }
    Text(label, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 16.sp, color = ink)
    IconButton(onClick = forward, enabled = next, modifier = Modifier.semantics { contentDescription = "Weiter" }) {
      Text("›", fontSize = 29.sp)
    }
  }
}

@Composable
internal fun Upcoming(date: LocalDate, days: Map<LocalDate, Moon>, select: (LocalDate) -> Unit) {
  val events = days.keys.sorted().filter { it > date && days.phaseOn(it) in
    listOf(Phase.FULL, Phase.NEW, Phase.FIRST_QUARTER, Phase.LAST_QUARTER) }.take(2)
  if (events.isEmpty()) return
  HorizontalDivider(color = Color(0xFF28282C))
  Text("NÄCHSTE PHASEN", fontSize = 11.sp, letterSpacing = 2.sp, color = gold,
    modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp))
  for (day in events) {
    Row(Modifier.fillMaxWidth().clickable { select(day) }.heightIn(min = 46.dp),
      verticalAlignment = Alignment.CenterVertically) {
      MoonDisc(days.getValue(day))
      Text(days.phaseOn(day).title, Modifier.padding(start = 14.dp).weight(1f), fontSize = 16.sp)
      Text(day.format(shortDate), color = muted, fontSize = 14.sp)
    }
  }
}

@Composable
internal fun Calendar(nasa: Nasa, series: Map<Int, Series>, date: LocalDate, zone: ZoneId, select: (LocalDate) -> Unit) {
  var month by remember { mutableStateOf(YearMonth.from(date)) }
  var retry by remember { mutableIntStateOf(0) }
  val dates = (1..month.lengthOfMonth()).map(month::atDay)
  var days by remember(month, zone) { mutableStateOf<Map<LocalDate, Moon>?>(null) }
  LaunchedEffect(month, zone, retry) {
    days = null
    days = nasa.days(dates, zone, series)
  }
  Navigation(month.format(monthText), month.minusMonths(1).year in series, month.plusMonths(1).year in series,
    { month = month.minusMonths(1) }, { month = month.plusMonths(1) })
  Row(Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
    for (name in listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")) {
      Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        Text(name, color = muted, fontSize = 13.sp)
      }
    }
  }
  val start = dates.first().dayOfWeek.value - 1
  for (week in 0 until (dates.size + start + 6) / 7) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
      for (weekday in 0..6) {
        val day = dates.getOrNull(week * 7 + weekday - start)
        val selected = day == date
        if (day == null) {
          Spacer(Modifier.weight(1f))
        } else {
          Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
            .background(if (selected) gold.copy(alpha = .17f) else Color.Transparent)
            .clickable { select(day) }.padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val moon = days?.get(day)
            if (moon != null) MoonDisc(moon) else Spacer(Modifier.size(21.dp))
            Spacer(Modifier.height(6.dp))
            Text(day.dayOfMonth.toString(), color = if (selected) gold else ink, fontSize = 15.sp)
          }
        }
      }
    }
  }
  if (days == null) Spinner() else if (days!!.size < dates.size) Retry { retry++ }
}

@Composable
private fun MoonDisc(moon: Moon) {
  Canvas(Modifier.size(21.dp)) {
    drawCircle(Color(0xFF36373E))
    val r = size.width / 2
    val shade = (1 - moon.light / 50).toFloat()
    // The projected terminator is a half ellipse.
    val lit = Path()
    for (i in 0..64) {
      val y = i / 32f - 1
      val x = sqrt(1 - y*y)
      if (i == 0) lit.moveTo(r, 0f) else lit.lineTo(r*(1+x), r*(1+y))
    }
    for (i in 64 downTo 0) {
      val y = i / 32f - 1
      lit.lineTo(r*(1 + shade*sqrt(1-y*y)), r*(1+y))
    }
    lit.close()
    scale(if (moon.waxing) 1f else -1f, 1f) { drawPath(lit, ink) }
  }
}
