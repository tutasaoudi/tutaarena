package com.mathmaster.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.engine.Eval
import com.mathmaster.engine.Exercises
import com.mathmaster.engine.Parser

/**
 * Basic-maths training: generated drills with engine-checked answers, plus a plot
 * lab whose curve, slope and integral are all evaluated on the device.
 */
@Composable
fun TrainingScreen(onBack: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    ScreenScaffold(title = tr("sec_training"), subtitle = tr("training_sub"), onBack = onBack) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("تمارين", "رسوم").forEachIndexed { index, label ->
                FilterChip(
                    selected = tab == index,
                    onClick = { tab = index },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (tab == 0) ExercisesPanel() else PlotPanel()
    }
}

@Composable
private fun ExercisesPanel() {
    val categories = Exercises.Category.entries
    var category by remember { mutableStateOf(0) }
    var level by remember { mutableStateOf(1) }
    var item by remember { mutableStateOf(Exercises.generate(categories[0], 1, 42L)) }
    var typed by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<String?>(null) }
    var solved by remember { mutableStateOf(0) }
    var attempts by remember { mutableStateOf(0) }
    var seed by remember { mutableStateOf(42L) }

    SectionCard(title = "تمارين أساسية — مولّدة ومصحّحة على الجهاز") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEachIndexed { index, c ->
                FilterChip(
                    selected = category == index,
                    onClick = {
                        category = index
                        item = Exercises.generate(categories[index], level, seed)
                        verdict = null
                        typed = ""
                    },
                    label = { Text(c.key, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..4).forEach { lv ->
                FilterChip(
                    selected = level == lv,
                    onClick = {
                        level = lv
                        item = Exercises.generate(categories[category], lv, seed)
                        verdict = null
                        typed = ""
                    },
                    label = { Text("مستوى $lv", style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.prompt, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        ExprField(label = "إجابتك", value = typed, onValueChange = { typed = it }, helper = "اكتب عدداً صحيحاً، أو كسراً مثل 3/4")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                attempts++
                val ok = Exercises.check(item.answer, typed)
                if (ok) solved++
                verdict = if (ok) "✓ صحيح — الإجابة المعتمدة: ${item.answer}" else "✗ غير صحيح بعد؛ راجع الخطوات"
            }) { Text("تحقّق") }
            OutlinedButton(onClick = {
                verdict = "الإجابة: ${item.answer}"
            }) { Text("أظهر الحل") }
            OutlinedButton(onClick = {
                seed += 1
                item = Exercises.generate(categories[category], level, seed)
                typed = ""
                verdict = null
            }) { Text("سؤال جديد") }
        }
        verdict?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(8.dp))
        Text("الخطوات (محسوبة من القيم نفسها):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        item.steps.forEach { step ->
            Text(
                "• $step",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        val accuracy = if (attempts == 0) "—" else "$solved/$attempts"
        Text(
            "الدقة: $accuracy · السؤال الحالي: ${item.category.key} · مستوى ${item.difficulty} · بذرة ${item.seed}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlotPanel() {
    var expression by remember { mutableStateOf("x^2 - 4*x + 3") }
    var xMin by remember { mutableStateOf("-1") }
    var xMax by remember { mutableStateOf("5") }
    var point by remember { mutableStateOf("2") }
    var summary by remember { mutableStateOf<String?>(null) }

    SectionCard(title = "رسوم الدوال — المشتقة والتكامل عددياً على الجهاز") {
        ExprField(label = "f(x)", value = expression, onValueChange = { expression = it })
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExprField(label = "x من", value = xMin, onValueChange = { xMin = it }, modifier = Modifier.weight(1f))
            ExprField(label = "x إلى", value = xMax, onValueChange = { xMax = it }, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        ExprField(label = "النقطة x₀", value = point, onValueChange = { point = it })
        Spacer(Modifier.height(8.dp))

        val lo = xMin.trim().toDoubleOrNull() ?: -1.0
        val hi = xMax.trim().toDoubleOrNull() ?: 5.0
        val x0 = point.trim().toDoubleOrNull() ?: 0.0
        val curve = remember(expression, lo, hi) { sample(expression, lo, hi, 240) }

        if (curve == null) {
            Text(
                "تعذر تحليل التعبير — جرّب مثل x^2 - 4*x + 3 أو sin(x) أو exp(-x)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            val accent = MaterialTheme.colorScheme.primary
            val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(vertical = 4.dp)
            ) {
                val w = size.width
                val h = size.height
                val minY = curve.minY
                val maxY = curve.maxY
                val spanY = (maxY - minY).takeIf { it > 1e-9 } ?: 1.0
                fun px(x: Double) = ((x - lo) / (hi - lo) * w).toFloat()
                fun py(y: Double) = (h - (y - minY) / spanY * h).toFloat()

                // grid
                for (i in 0..4) {
                    val gx = w * i / 4f
                    drawLine(grid, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                    val gy = h * i / 4f
                    drawLine(grid, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                }
                // axes
                if (minY <= 0.0 && maxY >= 0.0) drawLine(grid, Offset(0f, py(0.0)), Offset(w, py(0.0)), strokeWidth = 2f)

                val path = Path()
                var started = false
                curve.points.forEach { (x, y) ->
                    if (y.isFinite() && y in (minY - spanY)..(maxY + spanY)) {
                        if (!started) {
                            path.moveTo(px(x), py(y))
                            started = true
                        } else {
                            path.lineTo(px(x), py(y))
                        }
                    }
                }
                drawPath(path, accent, style = Stroke(width = 3f))

                // marker at x0
                curve.at(x0)?.let { y ->
                    if (y.isFinite()) {
                        drawCircle(accent, radius = 6f, center = Offset(px(x0), py(y)))
                        drawLine(grid, Offset(px(x0), 0f), Offset(px(x0), h), strokeWidth = 1f)
                    }
                }
            }

            Button(onClick = {
                val f = runCatching { Eval.eval(Parser.parse(expression), mapOf("x" to x0)) }.getOrNull()
                val h = 1e-5
                val slope = runCatching {
                    val a = Eval.eval(Parser.parse(expression), mapOf("x" to x0 - h))
                    val b = Eval.eval(Parser.parse(expression), mapOf("x" to x0 + h))
                    (b - a) / (2 * h)
                }.getOrNull()
                val area = runCatching {
                    val n = 400
                    val step = (hi - lo) / n
                    var sum = 0.0
                    for (i in 0 until n) {
                        val xa = lo + i * step
                        val xb = xa + step
                        val fa = Eval.eval(Parser.parse(expression), mapOf("x" to xa))
                        val fb = Eval.eval(Parser.parse(expression), mapOf("x" to xb))
                        sum += (fa + fb) / 2 * step
                    }
                    sum
                }.getOrNull()
                summary = buildString {
                    append("f($x0) = ${fmt(f)}")
                    append(" · f′($x0) ≈ ${fmt(slope)} (فرق مركزي h = 1e-5)")
                    append(" · ∫ من $lo إلى $hi ≈ ${fmt(area)} (شبه منحرف، 400 شريحة)")
                }
            }) { Text("اقرأ القيم") }
            summary?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "الرسم مبني على 240 عيّنة محسوبة بالمحرّك نفسه؛ والقيم رقمية (فرق مركزي وتكامل شبه منحرف) لا رمزية.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun fmt(v: Double?): String {
    if (v == null || !v.isFinite()) return "—"
    return String.format(java.util.Locale.US, "%.6g", v)
}

private class Sampled(val points: List<Pair<Double, Double>>, val minY: Double, val maxY: Double) {
    fun at(x: Double): Double? = points.minByOrNull { kotlin.math.abs(it.first - x) }?.second
}

private fun sample(expression: String, lo: Double, hi: Double, count: Int): Sampled? {
    if (hi <= lo) return null
    val parsed = runCatching { Parser.parse(expression) }.getOrNull() ?: return null
    val pts = ArrayList<Pair<Double, Double>>(count)
    val step = (hi - lo) / count
    for (i in 0..count) {
        val x = lo + i * step
        val y = runCatching { Eval.eval(parsed, mapOf("x" to x)) }.getOrNull() ?: Double.NaN
        pts.add(Pair(x, y))
    }
    val finite = pts.map { it.second }.filter { it.isFinite() }
    if (finite.isEmpty()) return null
    var minY = finite.min()
    var maxY = finite.max()
    // clamp outliers so a pole does not flatten the whole curve
    val median = finite.sorted()[finite.size / 2]
    val limit = maxOf(kotlin.math.abs(median) * 6, 4.0)
    minY = maxOf(minY, -limit)
    maxY = minOf(maxY, limit)
    if (maxY - minY < 1e-9) {
        maxY += 1.0
        minY -= 1.0
    }
    return Sampled(pts, minY, maxY)
}
