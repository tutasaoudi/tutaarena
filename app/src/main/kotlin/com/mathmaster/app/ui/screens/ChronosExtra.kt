package com.mathmaster.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.engine.FactorLab
import com.mathmaster.engine.Heartbeat
import com.mathmaster.engine.MatrixAudit
import com.mathmaster.engine.NumberTheory
import com.mathmaster.engine.Zeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.math.BigInteger
import java.util.Locale

/** Reference values printed in the manuscript; shown labelled, never as measurements. */
private val SPEC_ROWS = listOf(
    Triple("Split-Half", "1.21  (حدّ 0.80)", 0),
    Triple("LOO relative error", "0.46  (حدّ 0.40)", 1),
    Triple("Cross error T1→2 / T2→1", "0.85 / 0.63", 2),
    Triple("Rank-1 SVD energy (A1)", "86.1%", 3),
    Triple("M_corrected[2] correlation", "r = 0.979", 4)
)

@Composable
fun MatrixTab(outcome: FactorLab.Outcome?) {
    val entries = remember { MatrixAudit.auditAll() }
    SectionCard(title = tr("chronos_matrix")) {
        Text(
            "371 · 21919 · 6236 · 7919 · 90601",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        entries.forEach { entry ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${entry.sample.value}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.width(90.dp)
                    )
                    Text(
                        entry.factors,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    "${entry.classification} · ${entry.bits} ${tr("chronos_bits")} · ${entry.millis} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_gram")) {
        val gram = outcome?.qs?.gram
        if (gram == null) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            GramHeatMap(gram.block)
            Spacer(Modifier.height(8.dp))
            KeyValue("A", "${gram.rows} × ${gram.columns}")
            KeyValue(tr("chronos_rank"), "${gram.rankEstimate} / ${gram.columns}")
            KeyValue(tr("chronos_density"), String.format(Locale.US, "%.3f", gram.density))
            Text(
                gram.method,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_reference")) {
        val table = outcome?.qs?.heartbeat
        Text(
            "${tr("chronos_spec")}  ·  ${tr("chronos_measured")}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        SPEC_ROWS.forEach { row ->
            val measured = when (row.third) {
                0 -> if (table != null) String.format(Locale.US, "r = %.3f", table.splitHalf) else "—"
                1 -> if (table != null) String.format(Locale.US, "1−r = %.3f", table.leaveOneOut) else "—"
                2 -> if (table != null) String.format(Locale.US, "%.3f", table.reconstructionError) else "—"
                3 -> if (table != null) String.format(Locale.US, "%.1f%%", table.rank1Energy * 100) else "—"
                else -> if (table != null) "—" else "—"
            }
            KeyValue(row.first, "${row.second}   →   $measured")
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "المقاييس تختلف في تعريفها عن أرقام المخطوطة (مسافة مقابل ارتباط)، لذلك تُعرض منفصلة ولا تُقارن سطريًا.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_sigma_p")) {
        val table: Heartbeat.Table? = outcome?.qs?.heartbeat
        if (table == null) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                "R0…R${table.rowLabels - 1} × ${table.bands} bands · ${table.note}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            table.weights.forEachIndexed { index, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "R$index",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.width(34.dp)
                    )
                    Text(
                        row.joinToString("  ") { String.format(Locale.US, "%.2f", it * 19.0) },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "القيم أعلاه = الكثافة المقيسة × 19 لتقابل سلّم أوزان المخطوطة (0.65 – 1.69).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_bw_honest").take(30)) {
        Text(
            tr("chronos_bw_honest"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ZetaTab() {
    var zeros by remember { mutableStateOf<List<Zeta.Zero>>(emptyList()) }
    var count by remember { mutableStateOf(6) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SectionCard(title = tr("chronos_zero_t")) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(4, 6, 10).forEach { option ->
                FilterChip(
                    selected = count == option,
                    onClick = { count = option },
                    label = { Text("$option", style = MaterialTheme.typography.labelSmall) }
                )
            }
            OutlinedButton(
                onClick = {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            val found = kotlinx.coroutines.withContext(Dispatchers.Default) {
                                Zeta.zeros(count, 60.0)
                            }
                            zeros = found
                            busy = false
                        }
                    }
                }
            ) { Text(tr("chronos_compute")) }
        }
        Spacer(Modifier.height(8.dp))
        if (zeros.isEmpty()) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            zeros.forEach { zero ->
                val reference = zero.reference
                val error = if (reference != null) Math.abs(zero.t - reference) else null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "#${zero.index}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.width(34.dp)
                    )
                    Text(
                        String.format(Locale.US, "t = %.9f", zero.t),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        error?.let { String.format(Locale.US, "Δ = %.1e", it) } ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Z(t) = e^{iθ(t)} ζ(½+it) — أصفار حقيقية بحساب Euler–Maclaurin، والمقارنة مع القيم المنشورة.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun PemPanel(
    text: String,
    onText: (String) -> Unit,
    info: String?,
    onParse: () -> Unit
) {
    SectionCard(title = tr("chronos_pem")) {
        ExprField(
            label = tr("chronos_pem"),
            value = text,
            onValueChange = onText,
            singleLine = false,
            minLines = 3,
            placeholder = "-----BEGIN PUBLIC KEY-----",
            helper = "SPKI · PKCS#1 · PKCS#8 — يُستخرج N فقط"
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onParse) { Text(tr("chronos_parse")) }
        }
        info?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                it,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun VerifyPanel(
    modulus: BigInteger?,
    text: String,
    onText: (String) -> Unit,
    message: String?,
    ok: Boolean?,
    onVerify: () -> Unit
) {
    SectionCard(title = tr("chronos_verify")) {
        Text(
            tr("chronos_verify_hint"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        ExprField(
            label = "p, q",
            value = text,
            onValueChange = onText,
            helper = modulus?.let { "N = $it" }
        )
        Spacer(Modifier.height(6.dp))
        Button(onClick = onVerify) { Text(tr("chronos_verify")) }
        message?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = when (ok) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
fun GramHeatMap(block: List<DoubleArray>) {
    if (block.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        block.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                row.forEach { value ->
                    val alpha = (0.05 + value * 1.4).coerceIn(0.05, 1.0).toFloat()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(12.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = alpha),
                                RoundedCornerShape(2.dp)
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun KeyValue(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
        )
    }
}

/** Splits "p q", "p,q" or "p × q" into two integers. */
fun splitFactors(text: String): Pair<BigInteger, BigInteger>? {
    val parts = text.split(' ', ',', '×', '*', ';', '\n')
        .map { it.trim().replace("_", "") }
        .filter { it.isNotEmpty() }
    if (parts.size < 2) return null
    return try {
        BigInteger(parts[0]) to BigInteger(parts[1])
    } catch (_: Exception) {
        null
    }
}

/** Real verification: p·q must equal N and both must be prime. */
fun verifyFactors(n: BigInteger, p: BigInteger, q: BigInteger): Boolean =
    p.multiply(q) == n && NumberTheory.isPrime(p) && NumberTheory.isPrime(q)
