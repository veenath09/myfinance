package lk.myfinance.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.myfinance.data.Analytics
import lk.myfinance.data.DayTotals
import lk.myfinance.data.MonthTotals
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

/*
 * Small, dependency-free charts drawn on a Canvas.
 * Rules: one y-axis per chart, thin marks, 4dp rounded bar tops on the baseline, 2dp lines,
 * recessive grid, text in text colours (never the series colour), and a spoken summary for TalkBack.
 */

private val AXIS_W = 40.dp   // room for y labels on the left
private val AXIS_H = 20.dp   // room for x labels at the bottom
private val TOP_PAD = 14.dp  // room for end labels above the plot

/** A "nice" ceiling for the y-axis, split into 3 even steps (1, 2, 2.5, 5 × 10^n). */
internal fun niceMax(v: Long): Long {
    if (v <= 0) return 300_000 // LKR 3,000 placeholder scale for an empty chart
    val rough = v / 3.0
    val mag = 10.0.pow(kotlin.math.floor(log10(rough)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= rough }
    return (ceil(v / step) * step).toLong().coerceAtLeast((step * 3).toLong())
}

private class Plot(val left: Float, val top: Float, val right: Float, val bottom: Float, val max: Long) {
    val width get() = right - left
    val height get() = bottom - top
    fun y(v: Long) = bottom - (v.toFloat() / max) * height
}

private fun DrawScope.plot(max: Long): Plot =
    Plot(AXIS_W.toPx(), TOP_PAD.toPx(), size.width, size.height - AXIS_H.toPx(), niceMax(max))

private fun DrawScope.grid(p: Plot, tm: TextMeasurer, gridColor: Color, labelStyle: TextStyle) {
    for (i in 0..3) {
        val v = p.max * i / 3
        val y = p.y(v)
        drawLine(gridColor, Offset(p.left, y), Offset(p.right, y), strokeWidth = 1.dp.toPx())
        val layout = tm.measure(Analytics.compact(v), labelStyle)
        drawText(layout, topLeft = Offset(p.left - layout.size.width - 6.dp.toPx(), y - layout.size.height / 2f))
    }
}

private fun DrawScope.xLabel(tm: TextMeasurer, text: String, centerX: Float, p: Plot, style: TextStyle) {
    val layout = tm.measure(text, style)
    val x = (centerX - layout.size.width / 2f).coerceIn(p.left - 4.dp.toPx(), size.width - layout.size.width.toFloat())
    drawText(layout, topLeft = Offset(x, p.bottom + 4.dp.toPx()))
}

/** A bar with 4dp rounded top corners, square on the baseline. */
private fun DrawScope.bar(color: Color, x: Float, w: Float, top: Float, bottom: Float) {
    if (bottom - top < 0.5f) return
    val r = minOf(4.dp.toPx(), w / 2, bottom - top)
    val path = Path().apply {
        addRoundRect(RoundRect(x, top, x + w, bottom, CornerRadius(r), CornerRadius(r), CornerRadius.Zero, CornerRadius.Zero))
    }
    drawPath(path, color)
}

@Composable
private fun chartText() = TextStyle(color = MaterialTheme.ext.muted, fontSize = 10.sp)

/**
 * Running total this month (accent) against last month (grey) and the budget (dashed).
 * Answers "am I spending faster or slower than usual?".
 */
@Composable
fun PaceChart(
    thisMonth: List<Long>,
    lastMonth: List<Long>,
    budget: Long?,
    daysInMonth: Int,
    /** First day of the (finance) month; axis labels show real dates. */
    firstDay: java.time.LocalDate? = null,
    summary: String,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
) {
    val tm = rememberTextMeasurer()
    val style = chartText()
    val strong = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 11.sp)
    val accent = MaterialTheme.ext.chartExpense
    val grey = MaterialTheme.ext.muted.copy(alpha = 0.7f)
    val gridColor = MaterialTheme.ext.track
    val budgetColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = summary }) {
        val max = maxOf(thisMonth.maxOrNull() ?: 0, lastMonth.maxOrNull() ?: 0, budget ?: 0)
        val p = plot(max)
        grid(p, tm, gridColor, style)
        val days = maxOf(daysInMonth, lastMonth.size, 2)
        fun x(dayIndex: Int) = p.left + p.width * dayIndex / (days - 1)

        budget?.takeIf { it > 0 }?.let { b ->
            val y = p.y(b)
            drawLine(budgetColor, Offset(p.left, y), Offset(p.right, y), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            val l = tm.measure("Budget", style)
            drawText(l, topLeft = Offset(p.left + 4.dp.toPx(), y - l.size.height - 2.dp.toPx()))
        }

        fun line(values: List<Long>, color: Color) {
            if (values.isEmpty()) return
            val path = Path()
            values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), p.y(v)) else path.lineTo(x(i), p.y(v)) }
            drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        line(lastMonth, grey)
        line(thisMonth, accent)

        // Direct labels at the end of each line (no legend box needed for two named lines).
        fun endLabel(values: List<Long>, text: String, color: Color, s: TextStyle) {
            if (values.isEmpty()) return
            val i = values.lastIndex
            drawCircle(color, 4.dp.toPx(), Offset(x(i), p.y(values[i])))
            val l = tm.measure(text, s)
            val lx = (x(i) - l.size.width / 2f).coerceIn(p.left, size.width - l.size.width.toFloat())
            val ly = (p.y(values[i]) - l.size.height - 6.dp.toPx()).coerceAtLeast(0f)
            drawText(l, topLeft = Offset(lx, ly))
        }
        endLabel(lastMonth, "Last month", grey, style)
        endLabel(thisMonth, "This month", accent, strong)

        fun dayLabel(i: Int) = firstDay?.plusDays(i.toLong())?.let { if (it.dayOfMonth == 1 || i == 0) it.format(axisDate) else "${it.dayOfMonth}" } ?: "${i + 1}"
        xLabel(tm, dayLabel(0), x(0), p, style)
        xLabel(tm, dayLabel(14.coerceAtMost(days - 1)), x(14.coerceAtMost(days - 1)), p, style)
        xLabel(tm, dayLabel(days - 1), x(days - 1), p, style)
    }
}

/**
 * One bar per day. The daily limit is a dashed line; days over it use the "over" colour and are
 * also counted in the summary, so colour isn't the only signal. Tap a bar to pick that day.
 */
@Composable
fun DailyBars(
    days: List<DayTotals>,
    limit: Long?,
    selected: Int?,
    onSelect: (Int) -> Unit,
    summary: String,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp,
) {
    val tm = rememberTextMeasurer()
    val style = chartText()
    val color = MaterialTheme.ext.chartExpense
    val over = MaterialTheme.ext.locked
    val gridColor = MaterialTheme.ext.track
    val limitColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val n = days.size.coerceAtLeast(1)
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = summary }
            .pointerInput(n) {
                detectTapGestures { o ->
                    val left = AXIS_W.toPx()
                    if (o.x >= left) onSelect(((o.x - left) / ((size.width - left) / n)).toInt().coerceIn(0, n - 1))
                }
            },
    ) {
        val p = plot(maxOf(days.maxOfOrNull { it.spent } ?: 0, limit ?: 0))
        grid(p, tm, gridColor, style)
        val slot = p.width / n
        val gap = 2.dp.toPx()
        val w = (slot - gap).coerceAtLeast(1f)
        days.forEachIndexed { i, d ->
            val c = if (limit != null && d.spent > limit) over else color
            val a = if (selected == null || selected == i) 1f else 0.45f
            bar(c.copy(alpha = a), p.left + i * slot + gap / 2, w, p.y(d.spent), p.bottom)
        }
        limit?.takeIf { it > 0 }?.let { l ->
            val y = p.y(l)
            drawLine(limitColor, Offset(p.left, y), Offset(p.right, y), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            val lab = tm.measure("Daily limit", style)
            drawText(lab, topLeft = Offset(p.right - lab.size.width, y - lab.size.height - 2.dp.toPx()))
        }
        listOf(0, 7, 14, 21, n - 1).distinct().filter { it < n }.forEach { i ->
            xLabel(tm, "${days.getOrNull(i)?.date?.dayOfMonth ?: i + 1}", p.left + i * slot + slot / 2, p, style)
        }
    }
}

private val monthShort = DateTimeFormatter.ofPattern("MMM")

/** Income and spending per month, side by side. Tap a month to open it. */
@Composable
fun MonthBars(
    months: List<MonthTotals>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    summary: String,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
) {
    val tm = rememberTextMeasurer()
    val style = chartText()
    val inc = MaterialTheme.ext.chartIncome
    val exp = MaterialTheme.ext.chartExpense
    val gridColor = MaterialTheme.ext.track
    val n = months.size.coerceAtLeast(1)
    androidx.compose.foundation.layout.Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendKey(inc, "Income")
            LegendKey(exp, "Expenses")
        }
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .semantics { contentDescription = summary }
                .pointerInput(n) {
                    detectTapGestures { o ->
                        val left = AXIS_W.toPx()
                        if (o.x >= left) onSelect(((o.x - left) / ((size.width - left) / n)).toInt().coerceIn(0, n - 1))
                    }
                },
        ) {
            val p = plot(months.maxOfOrNull { maxOf(it.income, it.spent) } ?: 0)
            grid(p, tm, gridColor, style)
            val slot = p.width / n
            val gap = 2.dp.toPx()
            val pairW = slot * 0.72f
            val w = ((pairW - gap) / 2).coerceAtLeast(1f)
            months.forEachIndexed { i, m ->
                val a = if (selected == null || selected == i) 1f else 0.45f
                val x0 = p.left + i * slot + (slot - pairW) / 2
                bar(inc.copy(alpha = a), x0, w, p.y(m.income), p.bottom)
                bar(exp.copy(alpha = a), x0 + w + gap, w, p.y(m.spent), p.bottom)
            }
            val every = if (n > 8) 2 else 1
            months.forEachIndexed { i, m ->
                if ((n - 1 - i) % every == 0) xLabel(tm, m.month.format(monthShort), p.left + i * slot + slot / 2, p, style)
            }
        }
    }
}

@Composable
private fun LegendKey(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Dot(color, 10.dp)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

private val axisDate = java.time.format.DateTimeFormatter.ofPattern("d MMM")
