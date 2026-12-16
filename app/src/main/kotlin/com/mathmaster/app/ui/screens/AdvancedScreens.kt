package com.mathmaster.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.mathmaster.app.ui.plot.Viewport
import com.mathmaster.engine.Cx
import com.mathmaster.engine.Fmt
import com.mathmaster.engine.Geometry
import com.mathmaster.engine.LinearAlgebraOps
import com.mathmaster.engine.Matrix
import com.mathmaster.engine.SolveResult
import com.mathmaster.engine.Step

private val LA_OPS = listOf(
    "A + B", "A − B", "A × B", "det(A)", "inverse(A)", "rank(A)",
    "eigen(A)", "LU(A)", "QR(A)", "SVD(A)", "Solve Ax = b", "Orthonormal basis"
)

@Composable
fun LinearAlgebraScreen(vm: MainViewModel, onBack: () -> Unit) {
    var matrixA by remember { mutableStateOf("4, 3\n6, 3") }
    var matrixB by remember { mutableStateOf("1, 0\n0, 1") }
    var op by remember { mutableStateOf(LA_OPS[0]) }
    var menu by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    ScreenScaffold(title = tr("sec_linalg"), subtitle = tr("rows_cols_hint"), onBack = onBack) {
        SectionCard {
            Box {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(op, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    LA_OPS.forEach { item ->
                        DropdownMenuItem(text = { Text(item) }, onClick = { op = item; menu = false })
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            ExprField(
                label = tr("matrix_a"),
                value = matrixA,
                onValueChange = { matrixA = it },
                singleLine = false,
                minLines = 2,
                helper = tr("rows_cols_hint")
            )
            Spacer(Modifier.height(8.dp))
            ExprField(
                label = tr("matrix_b"),
                value = matrixB,
                onValueChange = { matrixB = it },
                singleLine = false,
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(onClick = { matrixA = "2, 1, 1\n4, -6, 0\n-2, 7, 2" }, label = { Text("3×3") })
                AssistChip(onClick = { matrixA = "1, 2, 3\n4, 5, 6\n7, 8, 10" }, label = { Text("3×3 (b)") })
                AssistChip(onClick = { matrixA = "1, 2\n3, 4" }, label = { Text("2×2") })
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    result = try {
                        val a = Matrix.parse(matrixA)
                        when (op) {
                            "A + B" -> LinearAlgebraOps.binary(a, Matrix.parse(matrixB), "+")
                            "A − B" -> LinearAlgebraOps.binary(a, Matrix.parse(matrixB), "-")
                            "A × B" -> LinearAlgebraOps.binary(a, Matrix.parse(matrixB), "*")
                            "det(A)" -> LinearAlgebraOps.determinant(a)
                            "inverse(A)" -> LinearAlgebraOps.inverse(a)
                            "rank(A)" -> LinearAlgebraOps.rank(a)
                            "eigen(A)" -> LinearAlgebraOps.eigen(a)
                            "LU(A)" -> LinearAlgebraOps.lu(a)
                            "QR(A)" -> LinearAlgebraOps.qr(a)
                            "SVD(A)" -> LinearAlgebraOps.svd(a)
                            "Solve Ax = b" -> LinearAlgebraOps.solveSystem(a, Matrix.parse(matrixB))
                            else -> LinearAlgebraOps.gramSchmidt(a)
                        }
                    } catch (e: Exception) {
                        SolveResult.fail("Linear algebra", e.message ?: "invalid matrix")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("calculate")) }
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "linalg",
            input = "$op | A = ${matrixA.replace("\n", "; ")} | B = ${matrixB.replace("\n", "; ")}",
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}

private data class GeoMode(val key: String, val label: String, val fields: List<String>)

private val GEO_MODES = listOf(
    GeoMode("dist2d", "المسافة بين نقطتين / Distance 2D", listOf("x₁", "y₁", "x₂", "y₂")),
    GeoMode("mid2d", "المنتصف / Midpoint", listOf("x₁", "y₁", "x₂", "y₂")),
    GeoMode("line2pts", "معادلة المستقيم / Line", listOf("x₁", "y₁", "x₂", "y₂")),
    GeoMode("pointline", "نقطة → مستقيم / Point-line", listOf("x₀", "y₀", "a", "b", "c")),
    GeoMode("lineintersect", "تقاطع مستقيمين / Lines", listOf("a₁", "b₁", "c₁", "a₂", "b₂", "c₂")),
    GeoMode("vectors", "المتجهات / Vectors 3D", listOf("u₁", "u₂", "u₃", "v₁", "v₂", "v₃")),
    GeoMode("plane", "مستوى من 3 نقاط / Plane", listOf("P₁x", "P₁y", "P₁z", "P₂x", "P₂y", "P₂z")),
    GeoMode("pointplane", "نقطة → مستوى / Point-plane", listOf("x₀", "y₀", "z₀", "a", "b", "c")),
    GeoMode("planes", "تقاطع مستويين / Plane ∩ plane", listOf("a₁", "b₁", "c₁", "d₁", "a₂", "b₂")),
    GeoMode("planeangle", "زاوية مستويين / Plane angle", listOf("a₁", "b₁", "c₁", "a₂", "b₂", "c₂"))
)

@Composable
fun GeometryScreen(vm: MainViewModel, onBack: () -> Unit) {
    var mode by remember { mutableStateOf(GEO_MODES[0]) }
    var menu by remember { mutableStateOf(false) }
    var values by remember { mutableStateOf(List(6) { "" }) }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    fun num(i: Int, default: Double = 0.0): Double =
        values.getOrNull(i)?.toDoubleOrNull() ?: default

    ScreenScaffold(title = tr("sec_geometry"), subtitle = mode.label, onBack = onBack) {
        SectionCard {
            Box {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    GEO_MODES.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m.label) },
                            onClick = { mode = m; values = List(6) { "" }; menu = false; result = null }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            mode.fields.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEachIndexed { idxInRow, label ->
                        val globalIndex = mode.fields.indexOf(label).coerceAtLeast(0).let { it }
                        NumberField(
                            label = label,
                            value = values.getOrElse(globalIndex + 0) { "" },
                            onValueChange = { newValue ->
                                val copy = values.toMutableList()
                                while (copy.size <= globalIndex) copy.add("")
                                copy[globalIndex] = newValue
                                values = copy
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            Button(
                onClick = {
                    result = try {
                        when (mode.key) {
                            "dist2d" -> Geometry.distance2D(num(0), num(1), num(2, 1.0), num(3, 1.0))
                            "mid2d" -> Geometry.midpoint2D(num(0), num(1), num(2, 1.0), num(3, 1.0))
                            "line2pts" -> Geometry.lineThroughPoints(num(0), num(1), num(2, 1.0), num(3, 1.0))
                            "pointline" -> Geometry.distancePointToLine2D(num(0), num(1), num(2, 1.0), num(3, 1.0), num(4))
                            "lineintersect" -> Geometry.lineIntersection(num(0), num(1), num(2), num(3), num(4), num(5))
                            "vectors" -> Geometry.vectorOps(
                                doubleArrayOf(num(0), num(1), num(2)),
                                doubleArrayOf(num(3), num(4), num(5))
                            )
                            "plane" -> Geometry.planeThroughPoints(
                                doubleArrayOf(num(0), num(1), num(2)),
                                doubleArrayOf(num(3), num(4), num(5)),
                                doubleArrayOf(0.0, 0.0, 1.0)
                            )
                            "pointplane" -> Geometry.distancePointToPlane(
                                num(0), num(1), num(2), num(3), num(4), 1.0,
                                -(num(3) * 0 + num(4) * 0 + 1.0 * 0)
                            )
                            "planes" -> Geometry.planesIntersection(num(0), num(1), num(2), num(3), num(4), num(5), 1.0, 0.0)
                            else -> Geometry.angleBetweenPlanes(num(0), num(1), num(2), num(3), num(4), 1.0)
                        }
                    } catch (e: Exception) {
                        SolveResult.fail("Geometry", e.message ?: "invalid input")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("calculate")) }
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "geometry",
            input = mode.key + " : " + mode.fields.joinToString(", ") { it },
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}

private val CX_OPS = listOf("z₁ + z₂", "z₁ − z₂", "z₁ × z₂", "z₁ ÷ z₂", "z₁ⁿ", "جذور z₁ / roots", "polar")

@Composable
fun ComplexScreen(vm: MainViewModel, onBack: () -> Unit) {
    var r1 by remember { mutableStateOf("3") }
    var i1 by remember { mutableStateOf("4") }
    var r2 by remember { mutableStateOf("1") }
    var i2 by remember { mutableStateOf("-2") }
    var nText by remember { mutableStateOf("3") }
    var op by remember { mutableStateOf(CX_OPS[0]) }
    var menu by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var points by remember { mutableStateOf(listOf<Pair<Double, Double>>()) }
    var viewport by remember { mutableStateOf(Viewport(-6.0, 6.0, -6.0, 6.0)) }

    ScreenScaffold(title = tr("sec_complex"), onBack = onBack) {
        SectionCard {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(label = "a₁", value = r1, onValueChange = { r1 = it }, modifier = Modifier.weight(1f))
                NumberField(label = "b₁", value = i1, onValueChange = { i1 = it }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(label = "a₂", value = r2, onValueChange = { r2 = it }, modifier = Modifier.weight(1f))
                NumberField(label = "b₂", value = i2, onValueChange = { i2 = it }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Box {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(op, style = MaterialTheme.typography.bodyMedium)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    CX_OPS.forEach { item -> DropdownMenuItem(text = { Text(item) }, onClick = { op = item; menu = false }) }
                }
            }
            Spacer(Modifier.height(8.dp))
            NumberField(label = "n", value = nText, onValueChange = { nText = it })
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    try {
                        val z1 = Cx(r1.toDoubleOrNull() ?: 0.0, i1.toDoubleOrNull() ?: 0.0)
                        val z2 = Cx(r2.toDoubleOrNull() ?: 0.0, i2.toDoubleOrNull() ?: 0.0)
                        val n = nText.toIntOrNull() ?: 3
                        val steps = mutableListOf<Step>()
                        steps.add(Step("z₁", z1.toLatex()))
                        steps.add(Step("z₂", z2.toLatex()))
                        steps.add(Step("|z₁|", Fmt.latexNum(z1.abs())))
                        steps.add(Step("arg(z₁)", "${Fmt.latexNum(Math.toDegrees(z1.arg()))}^\\circ"))
                        steps.add(Step("Polar form of z₁", "r = ${Fmt.num(z1.abs(), 6)},\\; \\theta = ${Fmt.num(z1.arg(), 6)}"))
                        val outcome: Cx? = when (op) {
                            "z₁ + z₂" -> z1 + z2
                            "z₁ − z₂" -> z1 - z2
                            "z₁ × z₂" -> z1 * z2
                            "z₁ ÷ z₂" -> z1 / z2
                            "z₁ⁿ" -> z1.pow(n)
                            else -> null
                        }
                        points = if (op == "جذور z₁ / roots") {
                            Cx.roots(z1, n).map { it.re to it.im }
                        } else listOf(z1.re to z1.im, z2.re to z2.im)
                        result = if (outcome != null) {
                            steps.add(Step("Result", outcome.toLatex()))
                            steps.add(Step("Polar form", outcome.toStringPolar()))
                            SolveResult(
                                title = op,
                                summary = outcome.toString(),
                                latex = outcome.toLatex(),
                                steps = steps
                            )
                        } else if (op == "جذور z₁ / roots") {
                            val roots = Cx.roots(z1, n)
                            steps.add(Step("n-th roots", roots.joinToString(",\\; ") { it.toLatex() }))
                            SolveResult(
                                title = "n-th roots",
                                summary = roots.joinToString(", ") { it.toString() },
                                latex = roots.joinToString(",\\; ") { it.toLatex() },
                                steps = steps
                            )
                        } else {
                            SolveResult(
                                title = "Polar form",
                                summary = "r = ${Fmt.num(z1.abs(), 8)}, θ = ${Fmt.num(Math.toDegrees(z1.arg()), 6)}°",
                                latex = "z_1 = ${Fmt.latexNum(z1.abs())}e^{i${Fmt.latexNum(z1.arg())}}",
                                steps = steps
                            )
                        }
                    } catch (e: Exception) {
                        result = SolveResult.fail("Complex", e.message ?: "error")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("calculate")) }
        }
        Spacer(Modifier.height(10.dp))
        Plot2D(
            viewport = viewport,
            functions = emptyList(),
            modifier = Modifier.fillMaxWidth(),
            height = 240.dp,
            highlights = points,
            onViewportChange = { viewport = it }
        )
        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "complex",
            input = "z1=$r1${if ((i1.toDoubleOrNull() ?: 0.0) < 0) "-" else "+"}${i1}i, z2=$r2${if ((i2.toDoubleOrNull() ?: 0.0) < 0) "-" else "+"}${i2}i",
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}
