package com.mathmaster.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.MainViewModel
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.NumberField
import com.mathmaster.app.ui.components.ResultSection
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.app.ui.plot.Plot2D
import com.mathmaster.app.ui.plot.Plot2DRenderer
import com.mathmaster.app.ui.plot.Plot3D
import com.mathmaster.app.ui.plot.PlotFunction2D
import com.mathmaster.app.ui.plot.PlotKind
import com.mathmaster.app.ui.plot.Viewport
import com.mathmaster.app.util.Export
import com.mathmaster.engine.Calculus
import com.mathmaster.engine.Conics
import com.mathmaster.engine.GraphAnalysis
import com.mathmaster.engine.Parser
import com.mathmaster.engine.SolveResult
import com.mathmaster.engine.toLatex
import com.mathmaster.engine.toText

private data class FnEntry(
    val id: Int,
    val text: String,
    val text2: String = "",
    val kind: PlotKind = PlotKind.CARTESIAN,
    val color: Int,
    val visible: Boolean = true
)

private val PALETTE = listOf(
    0xFF2D5BD1.toInt(), 0xFFD64550.toInt(), 0xFF0E9384.toInt(),
    0xFFE8A33D.toInt(), 0xFF7C5CD6.toInt(), 0xFF2E9E5B.toInt()
)

@Composable
fun GraphingScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var entries by remember {
        mutableStateOf(
            listOf(
                FnEntry(1, "sin(x)", color = PALETTE[0]),
                FnEntry(2, "x^2/4 - 2", color = PALETTE[1])
            )
        )
    }
    var nextId by remember { mutableStateOf(3) }
    var viewport by remember { mutableStateOf(Viewport(-10.0, 10.0, -6.0, 6.0)) }
    var newText by remember { mutableStateOf("") }
    var newText2 by remember { mutableStateOf("") }
    var newKind by remember { mutableStateOf(PlotKind.CARTESIAN) }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var highlights by remember { mutableStateOf(listOf<Pair<Double, Double>>()) }
    var tapInfo by remember { mutableStateOf("") }
    var pointX by remember { mutableStateOf("1") }
    var rangeA by remember { mutableStateOf("0") }
    var rangeB by remember { mutableStateOf("3.14") }
    val rootsLabel = tr("roots")
    val extremaLabel = tr("extrema")
    val intersectionsLabel = tr("intersections")

    val functions: List<PlotFunction2D> = remember(entries) {
        entries.filter { it.visible }.mapNotNull { entry ->
            try {
                val e = Parser.parseFunction(entry.text)
                val e2 = if (entry.kind == PlotKind.PARAMETRIC && entry.text2.isNotBlank())
                    Parser.parseFunction(entry.text2) else null
                PlotFunction2D(entry.id, entry.text, entry.kind, e, e2, entry.color)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun firstExpr() = functions.firstOrNull()?.expr

    ScreenScaffold(title = tr("sec_graphing"), subtitle = tr("functions"), onBack = onBack) {
        Plot2D(
            viewport = viewport,
            functions = functions,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)),
            height = 330.dp,
            highlights = highlights,
            onViewportChange = { viewport = it },
            onTapCoordinate = { x, y ->
                tapInfo = "(${fmt(x)}, ${fmt(y)})"
            }
        )
        if (tapInfo.isNotEmpty()) {
            Text(
                "📍 $tapInfo    x ∈ [${fmt(viewport.xMin)}, ${fmt(viewport.xMax)}]",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AssistChip(onClick = { viewport.zoomBy(0.7, 0.0, 0.0); viewport = viewport.copy() }, label = { Text("+") })
            AssistChip(onClick = { viewport.zoomBy(1.4, 0.0, 0.0); viewport = viewport.copy() }, label = { Text("−") })
            AssistChip(
                onClick = { viewport = Viewport(-10.0, 10.0, -6.0, 6.0); highlights = emptyList() },
                label = { Text(tr("reset_view")) }
            )
            AssistChip(
                onClick = {
                    val w = 1080
                    val h = 720
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(bitmap)
                    Plot2DRenderer.draw(
                        canvas, w.toFloat(), h.toFloat(), viewport, functions,
                        bgColor = AColor.WHITE,
                        gridColor = 0xFFDDDDDD.toInt(),
                        axisColor = 0xFF334155.toInt(),
                        textColor = 0xFF64748B.toInt(),
                        highlights = highlights
                    )
                    val file = Export.savePng(context, bitmap, "mathmaster-graph.png")
                    Export.share(context, file, "image/png")
                },
                label = { Text("PNG") }
            )
        }

        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("functions")) {
            entries.forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .background(androidx.compose.ui.graphics.Color(entry.color), RoundedCornerShape(3.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        entry.text.ifBlank { "—" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1
                    )
                    IconButton(onClick = {
                        entries = entries.map { if (it.id == entry.id) it.copy(visible = !it.visible) else it }
                    }) {
                        Icon(
                            if (entry.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = { entries = entries.filter { it.id != entry.id } }) {
                        Icon(Icons.Filled.Delete, contentDescription = tr("delete"), modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = newKind == PlotKind.CARTESIAN,
                    onClick = { newKind = PlotKind.CARTESIAN },
                    label = { Text("y=f(x)") }
                )
                FilterChip(
                    selected = newKind == PlotKind.POLAR,
                    onClick = { newKind = PlotKind.POLAR },
                    label = { Text("r(θ)") }
                )
                FilterChip(
                    selected = newKind == PlotKind.PARAMETRIC,
                    onClick = { newKind = PlotKind.PARAMETRIC },
                    label = { Text("(x(t),y(t))") }
                )
                FilterChip(
                    selected = newKind == PlotKind.IMPLICIT,
                    onClick = { newKind = PlotKind.IMPLICIT },
                    label = { Text("F(x,y)=0") }
                )
            }
            Spacer(Modifier.height(6.dp))
            ExprField(
                label = tr("function"),
                value = newText,
                onValueChange = { newText = it },
                placeholder = if (newKind == PlotKind.POLAR) "2cos(3theta)" else "sin(x)/x"
            )
            if (newKind == PlotKind.PARAMETRIC) {
                Spacer(Modifier.height(6.dp))
                ExprField(label = "y(t)", value = newText2, onValueChange = { newText2 = it }, placeholder = "sin(2t)")
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    if (newText.isBlank()) return@Button
                    val parsed = try {
                        Parser.parseFunction(if (newKind == PlotKind.IMPLICIT) newText else newText)
                    } catch (e: Exception) {
                        Toast.makeText(context, e.message, Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    parsed.hashCode()
                    entries = entries + FnEntry(
                        id = nextId,
                        text = newText,
                        text2 = newText2,
                        kind = newKind,
                        color = PALETTE[nextId % PALETTE.size]
                    )
                    nextId++
                    newText = ""
                    newText2 = ""
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("add"))
            }
        }

        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("analyse")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(onClick = {
                    val e = firstExpr() ?: return@AssistChip
                    val roots = GraphAnalysis.roots(e, "x", viewport.xMin, viewport.xMax)
                    highlights = roots.map { it to GraphAnalysis.safeEval(e, "x", it) }
                    result = SolveResult(
                        title = rootsLabel,
                        summary = if (roots.isEmpty()) "no root in the window"
                        else roots.joinToString(", ") { fmt(it) },
                        steps = listOf(
                            com.mathmaster.engine.Step(
                                "Roots in [${fmt(viewport.xMin)}, ${fmt(viewport.xMax)}]",
                                roots.joinToString(",\\; ") { com.mathmaster.engine.Fmt.latexNum(it) }
                            )
                        ),
                        exact = false
                    )
                }, label = { Text(tr("roots")) })
                AssistChip(onClick = {
                    val e = firstExpr() ?: return@AssistChip
                    val ext = GraphAnalysis.extrema(e, "x", viewport.xMin, viewport.xMax)
                    highlights = ext.map { it.x to it.y }
                    result = SolveResult(
                        title = extremaLabel,
                        summary = ext.joinToString(", ") { "(${fmt(it.x)}, ${fmt(it.y)}) ${it.kind}" },
                        steps = ext.map {
                            com.mathmaster.engine.Step(
                                it.kind,
                                "x = ${fmt(it.x)},\\; y = ${fmt(it.y)}"
                            )
                        },
                        exact = false
                    )
                }, label = { Text(tr("extrema")) })
                AssistChip(onClick = {
                    if (functions.size < 2) return@AssistChip
                    val pts = GraphAnalysis.intersections(
                        functions[0].expr, functions[1].expr, "x", viewport.xMin, viewport.xMax
                    )
                    highlights = pts
                    result = SolveResult(
                        title = intersectionsLabel,
                        summary = pts.joinToString(", ") { "(${fmt(it.first)}, ${fmt(it.second)})" },
                        steps = pts.map {
                            com.mathmaster.engine.Step(
                                "Intersection",
                                "(${fmt(it.first)},\\; ${fmt(it.second)})"
                            )
                        },
                        exact = false
                    )
                }, label = { Text(tr("intersections")) })
                AssistChip(onClick = {
                    val e = firstExpr() ?: return@AssistChip
                    val x0 = pointX.toDoubleOrNull() ?: 0.0
                    result = GraphAnalysis.tangent(e, "x", x0)
                    val y0 = GraphAnalysis.safeEval(e, "x", x0)
                    highlights = listOf(x0 to y0)
                }, label = { Text(tr("tangent")) })
                AssistChip(onClick = {
                    val e = firstExpr() ?: return@AssistChip
                    result = GraphAnalysis.analyze(e, "x", viewport.xMin, viewport.xMax)
                }, label = { Text(tr("analyse")) })
                AssistChip(onClick = {
                    if (functions.size >= 2) {
                        val a = rangeA.toDoubleOrNull() ?: 0.0
                        val b = rangeB.toDoubleOrNull() ?: 1.0
                        result = Calculus.areaBetween(
                            functions[0].label, functions[1].label, "x", a, b
                        )
                    }
                }, label = { Text(tr("area")) })
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = "${tr("tangent")} @ x",
                    value = pointX,
                    onValueChange = { pointX = it },
                    modifier = Modifier.weight(1f)
                )
                NumberField(label = tr("from"), value = rangeA, onValueChange = { rangeA = it }, modifier = Modifier.weight(1f))
                NumberField(label = tr("to"), value = rangeB, onValueChange = { rangeB = it }, modifier = Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "graphing",
            input = entries.joinToString("; ") { it.text },
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun Graph3DScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("sin(x)*cos(y)") }
    var xMin by remember { mutableStateOf("-3") }
    var xMax by remember { mutableStateOf("3") }
    var yMin by remember { mutableStateOf("-3") }
    var yMax by remember { mutableStateOf("3") }
    var yaw by remember { mutableStateOf(0.7f) }
    var pitch by remember { mutableStateOf(0.9f) }
    var zoom by remember { mutableStateOf(1.1f) }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    val expr = remember(input) {
        try {
            Parser.parseFunction(input)
        } catch (_: Exception) {
            null
        }
    }
    val xr = (xMin.toDoubleOrNull() ?: -3.0) to (xMax.toDoubleOrNull() ?: 3.0)
    val yr = (yMin.toDoubleOrNull() ?: -3.0) to (yMax.toDoubleOrNull() ?: 3.0)

    ScreenScaffold(title = tr("sec_graph3d"), subtitle = "z = f(x, y)", onBack = onBack) {
        Plot3D(
            expr = expr,
            xRange = xr,
            yRange = yr,
            yaw = yaw.toDouble(),
            pitch = pitch.toDouble(),
            zoom = zoom,
            modifier = Modifier.fillMaxWidth(),
            height = 360.dp,
            onInteraction = { dyaw, dpitch, dzoom ->
                yaw = (yaw + dyaw.toFloat())
                pitch = (pitch + dpitch.toFloat()).coerceIn(-1.5f, 1.5f)
                zoom = (zoom * dzoom).coerceIn(0.3f, 6f)
            }
        )
        Text(
            "↻ drag to rotate · pinch to zoom",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(10.dp))
        SectionCard(title = "z = f(x, y)") {
            ExprField(label = tr("function"), value = input, onValueChange = { input = it })
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(label = "x min", value = xMin, onValueChange = { xMin = it }, modifier = Modifier.weight(1f))
                NumberField(label = "x max", value = xMax, onValueChange = { xMax = it }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(label = "y min", value = yMin, onValueChange = { yMin = it }, modifier = Modifier.weight(1f))
                NumberField(label = "y max", value = yMax, onValueChange = { yMax = it }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(onClick = { yaw = 0.7f; pitch = 0.9f; zoom = 1.1f }, label = {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                })
                AssistChip(onClick = {
                    val bitmap = Bitmap.createBitmap(1000, 800, Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(bitmap)
                    com.mathmaster.app.ui.plot.Plot3DRenderer.draw(
                        canvas, 1000f, 800f, expr, xr, yr, yaw.toDouble(), pitch.toDouble(), zoom, 42,
                        bgColor = AColor.WHITE, gridColor = 0xFFCBD5E1.toInt(),
                        axisColor = 0xFF334155.toInt(), textColor = 0xFF475569.toInt()
                    )
                    val file = Export.savePng(context, bitmap, "mathmaster-surface.png")
                    Export.share(context, file, "image/png")
                }, label = { Text("PNG") })
                AssistChip(onClick = {
                    result = TrySurfaceAnalysis(expr)
                }, label = { Text(tr("analyse")) })
            }
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "graph3d", input = input, result = result)
        Spacer(Modifier.height(24.dp))
    }
}

private fun TrySurfaceAnalysis(expr: com.mathmaster.engine.Expr?): SolveResult {
    if (expr == null) return SolveResult.fail("Surface", "invalid expression")
    return Calculus.gradient(expr.toText(), listOf("x", "y")).let { grad ->
        SolveResult(
            title = "Surface analysis",
            summary = "z = ${expr.toText()}",
            steps = listOf(
                com.mathmaster.engine.Step("∂z/∂x", com.mathmaster.engine.Diff.d(expr, "x").toLatex()),
                com.mathmaster.engine.Step("∂z/∂y", com.mathmaster.engine.Diff.d(expr, "y").toLatex()),
                com.mathmaster.engine.Step("Critical points satisfy ∇z = 0", grad.summary)
            ),
            exact = true
        )
    }
}

@Composable
fun ConicsScreen(vm: MainViewModel, onBack: () -> Unit) {
    var input by remember { mutableStateOf("x^2/9 + y^2/4 = 1") }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var viewport by remember { mutableStateOf(Viewport(-8.0, 8.0, -6.0, 6.0)) }

    val plotExpr = remember(input) {
        try {
            val text = if (input.contains('=')) {
                Parser.parseEquation(input).zeroForm
            } else Parser.parse(input)
            Parser.parse(text.toText())
        } catch (_: Exception) {
            null
        }
    }
    val functions = remember(plotExpr, viewport) {
        if (plotExpr == null) emptyList()
        else listOf(
            PlotFunction2D(1, input, PlotKind.IMPLICIT, plotExpr, color = PALETTE[0])
        )
    }

    ScreenScaffold(title = tr("sec_conics"), subtitle = "A x² + B xy + C y² + D x + E y + F = 0", onBack = onBack) {
        SectionCard {
            ExprField(label = tr("equation"), value = input, onValueChange = { input = it })
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "x^2 + y^2 = 25",
                    "x^2/9 + y^2/4 = 1",
                    "y^2 = 8x",
                    "x^2 - y^2 = 9",
                    "x^2 + y^2 - 4x + 6y - 3 = 0"
                ).forEach { example ->
                    AssistChip(onClick = { input = example }, label = {
                        Text(example, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                    })
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { result = Conics.analyzeInput(input) }, modifier = Modifier.fillMaxWidth()) {
                Text(tr("analyse"))
            }
        }
        Spacer(Modifier.height(10.dp))
        Plot2D(
            viewport = viewport,
            functions = functions,
            modifier = Modifier.fillMaxWidth(),
            height = 300.dp,
            onViewportChange = { viewport = it }
        )
        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "conics", input = input, result = result)
        Spacer(Modifier.height(24.dp))
    }
}

private fun fmt(v: Double): String {
    val s = String.format(java.util.Locale.US, "%.4f", v)
    return s.trimEnd('0').trimEnd('.')
}
