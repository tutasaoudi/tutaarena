package com.mathmaster.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.KeypadButton
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.engine.Eval
import com.mathmaster.engine.Fmt
import com.mathmaster.engine.Parser

@Composable
fun CalculatorScreen(onBack: () -> Unit) {
    var expr by remember { mutableStateOf("") }
    var degreeMode by remember { mutableStateOf(false) }
    var memory by remember { mutableStateOf<Double?>(null) }
    var answer by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(listOf<String>()) }

    val preview: String = remember(expr, degreeMode) {
        if (expr.isBlank()) return@remember ""
        try {
            val e = Parser.parse(expr)
            val vars = if (memory != null) mapOf("M" to memory!!) else emptyMap()
            val value = Eval.eval(e, vars.ifEmpty { emptyMap<kotlin.String, Double>() }, degreeMode)
            Fmt.smart(value)
        } catch (e: Exception) {
            ""
        }
    }

    fun press(token: String) {
        expr += token
    }

    ScreenScaffold(title = tr("sec_calculator"), onBack = onBack) {
        SectionCard {
            ExprField(
                label = tr("input"),
                value = expr,
                onValueChange = { expr = it },
                placeholder = "sin(30) + 2^3",
                helper = if (preview.isNotEmpty()) "= $preview" else null
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !degreeMode,
                    onClick = { degreeMode = false },
                    label = { Text("RAD") }
                )
                Spacer(Modifier.width(6.dp))
                FilterChip(
                    selected = degreeMode,
                    onClick = { degreeMode = true },
                    label = { Text("DEG") }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (memory != null) "M = ${Fmt.num(memory!!, 8)}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { if (expr.isNotEmpty()) expr = expr.dropLast(1) }) {
                    Icon(Icons.Filled.Backspace, contentDescription = "delete")
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        SectionCard {
            val rows = listOf(
                listOf("sin(", "cos(", "tan(", "ln(", "log("),
                listOf("sqrt(", "^", "!", "pi", "e"),
                listOf("(", ")", "÷", "×", "−"),
                listOf("7", "8", "9", "4", "5"),
                listOf("6", "1", "2", "3", "0")
            )
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.forEach { key ->
                        KeypadButton(
                            text = key,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val insert = when (key) {
                                    "÷" -> "/"
                                    "×" -> "*"
                                    "−" -> "-"
                                    else -> key
                                }
                                press(insert)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KeypadButton(".", Modifier.weight(1f)) { press(".") }
                KeypadButton("+", Modifier.weight(1f)) { press("+") }
                KeypadButton("-", Modifier.weight(1f)) { press("-") }
                KeypadButton("×", Modifier.weight(1f)) { press("*") }
                KeypadButton("/", Modifier.weight(1f)) { press("/") }
                KeypadButton("=", Modifier.weight(1.4f), highlighted = true) {
                    try {
                        val e = Parser.parse(expr)
                        val vars = if (memory != null) mapOf("M" to memory!!) else emptyMap()
                        val value = Eval.eval(e, vars, degreeMode)
                        answer = Fmt.smart(value)
                        history = (listOf("$expr = ${Fmt.smart(value)}") + history).take(12)
                        expr = Fmt.num(value, 12)
                    } catch (ex: Exception) {
                        answer = "Error: ${ex.message}"
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("result")) {
            Text(
                answer ?: preview.ifEmpty { "—" },
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeypadButton("M+", Modifier.weight(1f)) {
                    try {
                        val v = Eval.eval(Parser.parse(expr), emptyMap(), degreeMode)
                        memory = (memory ?: 0.0) + v
                    } catch (_: Exception) {
                    }
                }
                KeypadButton("MR", Modifier.weight(1f)) { memory?.let { press(Fmt.num(it, 12)) } }
                KeypadButton("MC", Modifier.weight(1f)) { memory = null }
                KeypadButton("C", Modifier.weight(1f)) { expr = ""; answer = null }
            }
        }

        if (history.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            SectionCard(title = "History") {
                history.forEach { line ->
                    Text(
                        line,
                        modifier = Modifier.padding(vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        fontSize = 13.sp
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
