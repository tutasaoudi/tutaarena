package com.mathmaster.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.mathmaster.app.ui.components.SymbolRow
import com.mathmaster.engine.Calculus
import com.mathmaster.engine.GraphAnalysis
import com.mathmaster.engine.Parser
import com.mathmaster.engine.SolveResult

private val CALC_MODES = listOf(
    "derivative" to "المشتقة / Derivative",
    "integral" to "التكامل / Integral",
    "definite" to "التكامل المحدد / Definite",
    "limit" to "النهاية / Limit",
    "taylor" to "متسلسلة تايلور / Taylor",
    "analyze" to "تحليل الدالة / Analysis",
    "implicit" to "الاشتقاق الضمني / Implicit",
    "gradient" to "التدرج / Gradient",
    "area" to "المساحة بين منحنيين / Area"
)

@Composable
fun CalculusScreen(vm: MainViewModel, onBack: () -> Unit) {
    var mode by remember { mutableStateOf(CALC_MODES[0]) }
    var menuOpen by remember { mutableStateOf(false) }
    var f by remember { mutableStateOf("x^3 - 3x^2 + 2x") }
    var g by remember { mutableStateOf("x^2") }
    var variable by remember { mutableStateOf("x") }
    var order by remember { mutableStateOf("1") }
    var a by remember { mutableStateOf("0") }
    var b by remember { mutableStateOf("1") }
    var target by remember { mutableStateOf("0") }
    var center by remember { mutableStateOf("0") }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    fun compute() {
        val v = variable.ifBlank { "x" }
        result = when (mode.first) {
            "derivative" -> Calculus.derivative(f, v, order.toIntOrNull() ?: 1)
            "integral" -> Calculus.indefiniteIntegral(f, v)
            "definite" -> Calculus.definiteIntegral(f, v, a, b)
            "limit" -> Calculus.limit(f, v, target)
            "taylor" -> Calculus.taylor(f, v, center.toDoubleOrNull() ?: 0.0, order.toIntOrNull() ?: 5)
            "analyze" -> Calculus.analyze(f, v, a.toDoubleOrNull() ?: -10.0, b.toDoubleOrNull() ?: 10.0)
            "implicit" -> Calculus.implicitDerivative(f, v, "y")
            "gradient" -> Calculus.gradient(f, listOf(v, "y"))
            "area" -> Calculus.areaBetween(f, g, v, a.toDoubleOrNull() ?: 0.0, b.toDoubleOrNull() ?: 1.0)
            else -> SolveResult.fail("Calculus", "unknown mode")
        }
    }

    ScreenScaffold(title = tr("sec_calculus"), subtitle = mode.second, onBack = onBack) {
        SectionCard {
            Box {
                OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(mode.second, style = MaterialTheme.typography.bodyMedium)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    CALC_MODES.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item.second) },
                            onClick = {
                                mode = item
                                menuOpen = false
                                result = null
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            ExprField(
                label = if (mode.first == "area") "f(x)" else tr("function"),
                value = f,
                onValueChange = { f = it },
                placeholder = "x^3 - 3x^2 + 2x"
            )
            if (mode.first == "area") {
                Spacer(Modifier.height(8.dp))
                ExprField(label = "g(x)", value = g, onValueChange = { g = it })
            }
            Spacer(Modifier.height(6.dp))
            SymbolRow(listOf("x", "y", "^", "(", ")", "+", "-", "*", "/", "sin(", "cos(", "ln(", "e^", "sqrt(")) {
                f += it
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExprField(
                    label = tr("variable"),
                    value = variable,
                    onValueChange = { variable = it },
                    modifier = Modifier.width(90.dp)
                )
                when (mode.first) {
                    "derivative", "taylor" -> NumberField(
                        label = tr("order"),
                        value = order,
                        onValueChange = { order = it },
                        modifier = Modifier.weight(1f)
                    )
                    "limit" -> ExprField(
                        label = "→",
                        value = target,
                        onValueChange = { target = it },
                        modifier = Modifier.weight(1f)
                    )
                    "taylor" -> NumberField(label = "x₀", value = center, onValueChange = { center = it }, modifier = Modifier.weight(1f))
                    else -> Unit
                }
            }
            if (mode.first in listOf("definite", "area", "analyze")) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(label = tr("from"), value = a, onValueChange = { a = it }, modifier = Modifier.weight(1f))
                    NumberField(label = tr("to"), value = b, onValueChange = { b = it }, modifier = Modifier.weight(1f))
                }
            }
            if (mode.first == "taylor") {
                Spacer(Modifier.height(8.dp))
                NumberField(label = "x₀", value = center, onValueChange = { center = it })
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { compute() }, modifier = Modifier.fillMaxWidth()) {
                Text(tr("solve"))
            }
        }

        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "calculus", input = f, result = result)
        Spacer(Modifier.height(24.dp))
    }
}

private val SEQ_MODES = listOf(
    "list" to "تحليل متتالية / Analyse terms",
    "nth" to "الحد العام / n-th term",
    "series" to "مجموع متسلسلة / Series sum"
)

@Composable
fun SequencesScreen(vm: MainViewModel, onBack: () -> Unit) {
    var mode by remember { mutableStateOf(SEQ_MODES[0]) }
    var menuOpen by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf("2, 5, 8, 11") }
    var formula by remember { mutableStateOf("1/n^2") }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    ScreenScaffold(title = tr("sec_sequences"), subtitle = mode.second, onBack = onBack) {
        SectionCard {
            Box {
                OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(mode.second)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    SEQ_MODES.forEach { item ->
                        DropdownMenuItem(text = { Text(item.second) }, onClick = { mode = item; menuOpen = false })
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (mode.first == "list") {
                ExprField(
                    label = tr("data"),
                    value = data,
                    onValueChange = { data = it },
                    helper = tr("separator_hint")
                )
            } else {
                ExprField(label = "aₙ", value = formula, onValueChange = { formula = it }, placeholder = "1/n^2")
                Spacer(Modifier.height(6.dp))
                SymbolRow(listOf("n", "^", "(", ")", "+", "-", "*", "/", "!", "sqrt(")) { formula += it }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    result = when (mode.first) {
                        "list" -> try {
                            com.mathmaster.engine.Sequences.analyzeList(
                                com.mathmaster.engine.Statistics.parseData(data)
                            )
                        } catch (e: Exception) {
                            SolveResult.fail("Sequence", e.message ?: "invalid data")
                        }
                        "nth" -> com.mathmaster.engine.Sequences.nthTerm(formula, "n", 10)
                        else -> com.mathmaster.engine.Sequences.series(formula, "n", 1)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("solve")) }
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "sequences",
            input = if (mode.first == "list") data else formula,
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun GraphAnalysisPanel(
    fText: String,
    variable: String,
    from: Double,
    to: Double,
    onResult: (SolveResult) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = {
            try {
                val e = Parser.parse(fText)
                onResult(GraphAnalysis.analyze(e, variable, from, to))
            } catch (_: Exception) {
            }
        }) { Text(tr("analyse"), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)) }
    }
}
