package com.mathmaster.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import com.mathmaster.app.ui.components.ResultSection
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.app.ui.components.SymbolRow
import com.mathmaster.engine.EquationSolver
import com.mathmaster.engine.SolveResult
import com.mathmaster.engine.SystemSolver

@Composable
fun EquationScreen(vm: MainViewModel, onBack: () -> Unit) {
    var input by remember { mutableStateOf("x^2 - 5x + 6 = 0") }
    var variable by remember { mutableStateOf("x") }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    ScreenScaffold(title = tr("sec_equations"), subtitle = tr("tagline"), onBack = onBack) {
        SectionCard(title = tr("equation")) {
            ExprField(
                label = tr("equation"),
                value = input,
                onValueChange = { input = it },
                placeholder = "2x + 3 = 7"
            )
            Spacer(Modifier.height(8.dp))
            SymbolRow(
                listOf("x", "y", "z", "=", "^", "(", ")", "+", "-", "*", "/", "sqrt(", "abs(", "pi")
            ) { input = input + it }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                ExprField(
                    label = tr("variable"),
                    value = variable,
                    onValueChange = { variable = it },
                    modifier = Modifier.width(110.dp)
                )
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        result = EquationSolver.solve(input, variable.ifBlank { null })
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("solve")) }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "x^2 - 5x + 6 = 0",
                "x^3 - 6x^2 + 11x - 6 = 0",
                "2^x = 8",
                "ln(x) = 2",
                "sin(x) = 1/2",
                "|x - 3| = 5",
                "sqrt(x+1) = 2",
                "1/x + 1/(x+1) = 1"
            ).forEach { example ->
                AssistChip(
                    onClick = { input = example },
                    label = {
                        Text(
                            example,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "equations", input = input, result = result)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SystemsScreen(vm: MainViewModel, onBack: () -> Unit) {
    var input by remember { mutableStateOf("x + y = 3\nx - y = 1") }
    var result by remember { mutableStateOf<SolveResult?>(null) }

    ScreenScaffold(title = tr("sec_systems"), subtitle = tr("system_hint"), onBack = onBack) {
        SectionCard(title = tr("system_hint")) {
            ExprField(
                label = tr("input"),
                value = input,
                onValueChange = { input = it },
                singleLine = false,
                minLines = 4,
                placeholder = "x + y = 3\nx - y = 1"
            )
            Spacer(Modifier.height(10.dp))
            Row {
                AssistChip(
                    onClick = { input = "x + y = 3\nx - y = 1" },
                    label = { Text("2×2", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(end = 6.dp)
                )
                AssistChip(
                    onClick = { input = "x + y + z = 6\n2x - y + z = 3\nx + 2y - z = 2" },
                    label = { Text("3×3", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(end = 6.dp)
                )
                AssistChip(
                    onClick = { input = "x^2 + y^2 = 25\ny = x" },
                    label = { Text("nonlinear", style = MaterialTheme.typography.labelSmall) }
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { result = SystemSolver.solve(input) }, modifier = Modifier.fillMaxWidth()) {
                Text(tr("solve"))
            }
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(vm = vm, sectionKey = "systems", input = input, result = result)
        Spacer(Modifier.height(24.dp))
    }
}
