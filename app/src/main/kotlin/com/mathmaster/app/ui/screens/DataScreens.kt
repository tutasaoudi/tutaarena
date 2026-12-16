package com.mathmaster.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.MainViewModel
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.NumberField
import com.mathmaster.app.ui.components.ResultSection
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.app.ui.plot.Plot2D
import com.mathmaster.app.ui.plot.ScatterPlot
import com.mathmaster.app.ui.plot.Viewport
import com.mathmaster.app.util.Export
import com.mathmaster.engine.Fmt
import com.mathmaster.engine.Odes
import com.mathmaster.engine.SolveResult
import com.mathmaster.engine.Statistics
import com.mathmaster.engine.Step
import com.mathmaster.engine.Transforms

@Composable
fun OdeScreen(vm: MainViewModel, onBack: () -> Unit) {
    var input by remember { mutableStateOf("y' = x + y") }
    var x0 by remember { mutableStateOf("0") }
    var y0 by remember { mutableStateOf("1") }
    var dy0 by remember { mutableStateOf("0") }
    var xEnd by remember { mutableStateOf("3") }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var curve by remember { mutableStateOf(listOf<Pair<Double, Double>>()) }

    ScreenScaffold(title = tr("sec_ode"), onBack = onBack) {
        SectionCard {
            ExprField(label = tr("equation"), value = input, onValueChange = { input = it }, placeholder = "y' = x + y")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                TextButton(onClick = { input = "y' = x + y" }) { Text("y' = x + y", style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { input = "y' = y" }) { Text("y' = y", style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { input = "y'' + 3y' + 2y = 0" }) {
                    Text("y'' + 3y' + 2y = 0", style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(label = tr("x0"), value = x0, onValueChange = { x0 = it }, modifier = Modifier.weight(1f))
                NumberField(label = tr("y0"), value = y0, onValueChange = { y0 = it }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(label = tr("y0_prime"), value = dy0, onValueChange = { dy0 = it }, modifier = Modifier.weight(1f))
                NumberField(label = tr("x_end"), value = xEnd, onValueChange = { xEnd = it }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val x0v = x0.toDoubleOrNull() ?: 0.0
                    val y0v = y0.toDoubleOrNull() ?: 1.0
                    val dyv = dy0.toDoubleOrNull() ?: 0.0
                    val xev = xEnd.toDoubleOrNull() ?: 3.0
                    result = Odes.solve(input, x0v, y0v, dyv, xev)
                    curve = try {
                        val norm = input.replace("dy/dx", "Y1").replace("y'", "Y1")
                        if (norm.contains("Y2")) emptyList()
                        else {
                            val eq = com.mathmaster.engine.Parser.parseEquation(norm)
                            val f = if (eq.lhs == com.mathmaster.engine.Expr.Sym("Y1")) eq.rhs
                            else com.mathmaster.engine.neg(
                                com.mathmaster.engine.subst(eq.zeroForm, "Y1", com.mathmaster.engine.Expr.ZERO)
                            )
                            com.mathmaster.engine.Numerics.rk4(
                                { x, y -> com.mathmaster.engine.Eval.eval(f, mapOf("x" to x, "y" to y)) },
                                x0v, y0v, xev, 400
                            )
                        }
                    } catch (_: Exception) {
                        emptyList()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("solve")) }
        }
        if (curve.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            NumericalCurve(curve)
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "ode", input = input, result = result)
        Spacer(Modifier.height(24.dp))
    }
}

/** Polyline plot for numerically computed solutions (RK4 points). */
@Composable
private fun NumericalCurve(points: List<Pair<Double, Double>>) {
    val bg = MaterialTheme.colorScheme.surface.toArgb()
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f).toArgb()
    androidx.compose.foundation.Canvas(
        Modifier
            .fillMaxWidth()
            .height(230.dp)
    ) {
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val w = size.width
            val h = size.height
            native.drawColor(bg)
            if (points.size < 2) return@drawIntoCanvas
            val minX = points.minOf { it.first }
            val maxX = points.maxOf { it.first }
            val minY = points.minOf { it.second }
            val maxY = points.maxOf { it.second }
            val spanX = (maxX - minX).takeIf { it > 1e-12 } ?: 1.0
            val spanY = (maxY - minY).takeIf { it > 1e-12 } ?: 1.0
            val gridPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = grid
                strokeWidth = 1.5f
            }
            for (k in 0..4) {
                val gy = h * k / 4f
                native.drawLine(0f, gy, w, gy, gridPaint)
            }
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                strokeWidth = 4f
                style = android.graphics.Paint.Style.STROKE
                strokeJoin = android.graphics.Paint.Join.ROUND
                strokeCap = android.graphics.Paint.Cap.ROUND
            }
            val path = android.graphics.Path()
            points.forEachIndexed { index, p ->
                val px = ((p.first - minX) / spanX * (w - 30f) + 15f).toFloat()
                val py = (h - 15f - (p.second - minY) / spanY * (h - 30f)).toFloat()
                if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            native.drawPath(path, paint)
            val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                textSize = 26f
            }
            native.drawText("y(${String.format(java.util.Locale.US, "%.4f", maxX)}) = ${String.format(java.util.Locale.US, "%.5f", points.last().second)}", 16f, 30f, textPaint)
        }
    }
}

private val STAT_MODES = listOf(
    "describe" to "وصفي / Descriptive",
    "regression" to "انحدار / Regression",
    "normal" to "التوزيع الطبيعي / Normal",
    "binomial" to "ثنائي الحد / Binomial",
    "confidence" to "فترة الثقة / CI",
    "ztest" to "اختبار z",
    "ttest" to "اختبار t"
)

@Composable
fun StatisticsScreen(vm: MainViewModel, onBack: () -> Unit) {
    var mode by remember { mutableStateOf(STAT_MODES[0]) }
    var menu by remember { mutableStateOf(false) }
    var dataX by remember { mutableStateOf("1, 2, 3, 4, 5") }
    var dataY by remember { mutableStateOf("2.1, 4.0, 6.2, 8.1, 10.0") }
    var mean by remember { mutableStateOf("0") }
    var sd by remember { mutableStateOf("1") }
    var xValue by remember { mutableStateOf("1.96") }
    var nText by remember { mutableStateOf("30") }
    var kText by remember { mutableStateOf("5") }
    var pText by remember { mutableStateOf("0.5") }
    var muText by remember { mutableStateOf("0") }
    var alphaText by remember { mutableStateOf("0.05") }
    var levelText by remember { mutableStateOf("0.95") }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var scatter by remember { mutableStateOf(listOf<Pair<Double, Double>>()) }
    var line by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    ScreenScaffold(title = tr("sec_statistics"), subtitle = mode.second, onBack = onBack) {
        SectionCard {
            Box {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text(mode.second) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    STAT_MODES.forEach { m ->
                        DropdownMenuItem(text = { Text(m.second) }, onClick = { mode = m; menu = false; result = null })
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            when (mode.first) {
                "describe" -> ExprField(label = tr("data"), value = dataX, onValueChange = { dataX = it }, helper = tr("separator_hint"))
                "regression" -> {
                    ExprField(label = "x", value = dataX, onValueChange = { dataX = it }, helper = tr("separator_hint"))
                    Spacer(Modifier.height(8.dp))
                    ExprField(label = "y", value = dataY, onValueChange = { dataY = it })
                }
                "normal" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(label = "μ", value = mean, onValueChange = { mean = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "σ", value = sd, onValueChange = { sd = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "x", value = xValue, onValueChange = { xValue = it }, modifier = Modifier.weight(1f))
                    }
                }
                "binomial" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(label = "n", value = nText, onValueChange = { nText = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "p", value = pText, onValueChange = { pText = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "k", value = kText, onValueChange = { kText = it }, modifier = Modifier.weight(1f))
                    }
                }
                "confidence" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(label = "x̄", value = mean, onValueChange = { mean = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "s", value = sd, onValueChange = { sd = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "n", value = nText, onValueChange = { nText = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "1−α", value = levelText, onValueChange = { levelText = it }, modifier = Modifier.weight(1f))
                    }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(label = "x̄", value = mean, onValueChange = { mean = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "s", value = sd, onValueChange = { sd = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "n", value = nText, onValueChange = { nText = it }, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(label = "μ₀", value = muText, onValueChange = { muText = it }, modifier = Modifier.weight(1f))
                        NumberField(label = "α", value = alphaText, onValueChange = { alphaText = it }, modifier = Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    result = try {
                        when (mode.first) {
                            "describe" -> Statistics.describe(Statistics.parseData(dataX))
                            "regression" -> {
                                val x = Statistics.parseData(dataX)
                                val y = Statistics.parseData(dataY)
                                scatter = x.indices.map { x[it] to y.getOrElse(it) { 0.0 } }
                                Statistics.regressionParams(x, y)?.let { line = it.slope to it.intercept }
                                Statistics.linearRegression(x, y)
                            }
                            "normal" -> Statistics.normal(
                                mean.toDoubleOrNull() ?: 0.0,
                                sd.toDoubleOrNull() ?: 1.0,
                                xValue.toDoubleOrNull() ?: 0.0
                            )
                            "binomial" -> Statistics.binomial(
                                nText.toIntOrNull() ?: 10,
                                pText.toDoubleOrNull() ?: 0.5,
                                kText.toIntOrNull() ?: 0
                            )
                            "confidence" -> Statistics.confidenceInterval(
                                mean.toDoubleOrNull() ?: 0.0,
                                sd.toDoubleOrNull() ?: 1.0,
                                nText.toIntOrNull() ?: 2,
                                levelText.toDoubleOrNull() ?: 0.95
                            )
                            "ztest" -> Statistics.zTest(
                                mean.toDoubleOrNull() ?: 0.0,
                                sd.toDoubleOrNull() ?: 1.0,
                                nText.toIntOrNull() ?: 2,
                                muText.toDoubleOrNull() ?: 0.0,
                                alphaText.toDoubleOrNull() ?: 0.05
                            )
                            else -> Statistics.tTest(
                                mean.toDoubleOrNull() ?: 0.0,
                                sd.toDoubleOrNull() ?: 1.0,
                                nText.toIntOrNull() ?: 2,
                                muText.toDoubleOrNull() ?: 0.0,
                                alphaText.toDoubleOrNull() ?: 0.05
                            )
                        }
                    } catch (e: Exception) {
                        SolveResult.fail("Statistics", e.message ?: "invalid input")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("calculate")) }
        }
        if (mode.first == "regression" && scatter.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            ScatterPlot(points = scatter, line = line, height = 260.dp)
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "statistics", input = dataX, result = result)
        Spacer(Modifier.height(24.dp))
    }
}

private val TR_MODES = listOf(
    "laplace" to "تحويل لابلاس / Laplace",
    "inverse" to "لابلاس العكسي / Inverse Laplace",
    "fourier" to "متسلسلة فورييه / Fourier series",
    "dft" to "تحويل فورييه المتقطع / DFT"
)

@Composable
fun TransformsScreen(vm: MainViewModel, onBack: () -> Unit) {
    var mode by remember { mutableStateOf(TR_MODES[0]) }
    var menu by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("t^2") }
    var terms by remember { mutableStateOf("5") }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var dftSamples by remember { mutableStateOf("1, 2, 3, 4") }

    ScreenScaffold(title = tr("sec_transforms"), subtitle = mode.second, onBack = onBack) {
        SectionCard {
            Box {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text(mode.second) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    TR_MODES.forEach { m -> DropdownMenuItem(text = { Text(m.second) }, onClick = { mode = m; menu = false }) }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (mode.first == "dft") {
                ExprField(label = tr("data"), value = dftSamples, onValueChange = { dftSamples = it })
            } else {
                ExprField(
                    label = if (mode.first == "inverse") "F(s)" else "f(t)",
                    value = input,
                    onValueChange = { input = it }
                )
            }
            if (mode.first == "fourier") {
                Spacer(Modifier.height(8.dp))
                NumberField(label = "terms", value = terms, onValueChange = { terms = it })
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    result = try {
                        when (mode.first) {
                            "laplace" -> Transforms.laplace(com.mathmaster.engine.Parser.parse(input), "t", "s")
                            "inverse" -> Transforms.inverseLaplace(input, "s", "t")
                            "fourier" -> Transforms.fourierSeries(input, "x", terms.toIntOrNull() ?: 5)
                            else -> Transforms.dft(Statistics.parseData(dftSamples))
                        }
                    } catch (e: Exception) {
                        SolveResult.fail("Transforms", e.message ?: "invalid input")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("calculate")) }
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "transforms",
            input = if (mode.first == "dft") dftSamples else input,
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun HistoryScreen(vm: MainViewModel, onBack: () -> Unit) {
    val problems by vm.problems.collectAsState()
    val context = LocalContext.current
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("← " + tr("back")) }
                Text(
                    tr("sec_history"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (problems.isNotEmpty()) {
                    TextButton(onClick = { vm.clearAll() }) { Text(tr("clear_all")) }
                }
            }
            if (problems.isEmpty()) {
                Text(
                    tr("history_empty"),
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(problems, key = { it.id }) { problem ->
                        Card(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        problem.section,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { vm.toggleFavorite(problem) }) {
                                        Icon(
                                            if (problem.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                            contentDescription = tr("favorites"),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { Export.shareText(context, problem.stepsText) }) {
                                        Icon(Icons.Filled.Share, contentDescription = tr("share"), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { vm.delete(problem.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = tr("delete"), modifier = Modifier.size(18.dp))
                                    }
                                }
                                Text(
                                    problem.input.take(120),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    problem.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                if (!problem.exact) {
                                    Text(
                                        tr("approx"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
