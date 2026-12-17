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

@Composable
fun HgsTab(n: BigInteger?, threads: Int) {
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<com.mathmaster.engine.Hgs.Result?>(null) }
    val scope = rememberCoroutineScope()
    SectionCard(title = "HGS — غربال هجين متوازٍ (1LP/2LP + SQUFOF + Markowitz)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = n != null && !busy,
                onClick = {
                    val target = n ?: return@Button
                    busy = true
                    scope.launch {
                        val outcome = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.Hgs.factor(target, budgetMs = 20_000L, workers = threads, bias = 128)
                        }
                        result = outcome
                        busy = false
                    }
                }
            ) { Text(if (busy) "…" else "تشغيل HGS") }
            OutlinedButton(enabled = !busy, onClick = { result = null }) { Text("مسح") }
        }
        Spacer(Modifier.height(8.dp))
        val r = result
        if (r == null) {
            Text(
                "عدّادات حقيقية: علاقات/ثانية، مقاطع، مرشحون، انقسامات SQUFOF، وزمن كل مرحلة.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val seconds = if (r.collectMs > 0) r.collectMs / 1000.0 else (r.millis / 1000.0)
            val rate = if (seconds > 0) (r.fullRelations + r.combinedRelations) / seconds else 0.0
            KeyValue("rel/s", String.format(Locale.US, "%.2f", rate))
            KeyValue("علاقات كاملة / مدمجة / مطلوبة", "${r.fullRelations} / ${r.combinedRelations} / ${r.factorBaseSize + 12}")
            KeyValue("جزئية (1LP+2LP) · دورات", "${r.partialRelations} · ${r.cycles}")
            KeyValue("مرشحون · انقسامات SQUFOF", "${r.candidates} · ${r.splits}")
            KeyValue("قاعدة العوامل · bias", "${r.factorBaseSize} · ${r.bias}")
            KeyValue("Markowitz (ms) · اعتماديات", "${r.markowitzMs} · ${r.dependencies}")
            KeyValue("جمع / حل / جذر (ms)", "${r.collectMs} / ${r.solveMs} / ${r.sqrtMs}")
            KeyValue("الزمن الكلي (ms)", r.millis.toString())
            Spacer(Modifier.height(6.dp))
            Text(r.method, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(r.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text("عمال الغربال (قياسات فعلية)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            r.workers.forEach { w ->
                Text(
                    String.format(Locale.US, "W#%d · %s · مقاطع %d · مرشحون %d · انقسامات %d · علاقات %d · %d ms",
                        w.id, w.role, w.blocks, w.candidates, w.splits, w.relations, w.millis),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "نطاق صادق: الغربال هنا أحادي كثير الحدود (ليس SIQS متعدد الحدود)؛ M_dual و1LP/2LP فوق علاقات حقيقية.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CmveTab(n: BigInteger?, threads: Int) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var constants by remember { mutableStateOf<com.mathmaster.engine.RsaMath.Constants?>(null) }
    var cross by remember { mutableStateOf<com.mathmaster.engine.CrossCheck.Result?>(null) }
    val scope = rememberCoroutineScope()
    SectionCard(title = "CMVE — تدقيق العوامل والأس العام λ(N)") {
        Text(
            "ألصق العاملين p و q (مفصولين بفاصلة أو مسافة). يُعاد ضربها، وتُصدر شهادات أولية، ويُحسب λ/φ/d/CRT ويُتحقق a^λ ≡ 1 على 16 قاعدة.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        ExprField(label = "p, q", value = text, onValueChange = { text = it }, helper = n?.let { "N = $it" })
        Spacer(Modifier.height(6.dp))
        Button(
            enabled = n != null && !busy,
            onClick = {
                val modulus = n ?: return@Button
                val pair = splitFactors(text)
                if (pair == null) {
                    message = "تعذر قراءة العاملين"
                    constants = null
                    return@Button
                }
                busy = true
                scope.launch {
                    val (p, q) = pair
                    val productOk = p.multiply(q) == modulus
                    val derived = kotlinx.coroutines.withContext(Dispatchers.Default) {
                        if (productOk) com.mathmaster.engine.RsaMath.derive(p, q, BigInteger.valueOf(65537), 8_000) else null
                    }
                    constants = derived
                    cross = if (derived != null) {
                        kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.CrossCheck.crtAgreesWithDirect(
                                modulus, p, q, derived.d, derived.dp, derived.dq, derived.qInv, samples = 6
                            )
                        }
                    } else {
                        null
                    }
                    message = if (!productOk) "p · q ≠ N — لا يمكن المتابعة"
                    else if (derived == null) "p·q = N لكن λ غير قابل للاشتقاق (gcd(e, λ) ≠ 1)"
                    else "p · q = N ✓ · تحقق الأس على ${derived.basesPassed}/${derived.basesTested} قاعدة"
                    busy = false
                }
            }
        ) { Text(if (busy) "…" else "تدقيق فوري") }
        message?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        }
        val c = constants
        if (c != null) {
            Spacer(Modifier.height(8.dp))
            Text("λ(N) · ${c.lambda.bitLength()} bits", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            Text(c.lambda.toString(), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
            Spacer(Modifier.height(4.dp))
            Text("φ(N) · φ/λ = ${String.format(Locale.US, "%.3f", c.ratio)}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            Text(c.phi.toString(), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
            Spacer(Modifier.height(4.dp))
            KeyValue("e", c.e.toString())
            KeyValue("e_min", c.eMin.toString())
            KeyValue("d", "${c.d} (${c.d.bitLength()} bits)")
            KeyValue("d_p", c.dp.toString())
            KeyValue("d_q", c.dq.toString())
            KeyValue("q⁻¹ mod p", c.qInv.toString())
            Spacer(Modifier.height(6.dp))
            Text("شهادة p: ${c.pCert.method}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            Text(c.pCert.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("شهادة q: ${c.qCert.method}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            Text(c.qCert.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            cross?.let { verdict ->
                Spacer(Modifier.height(4.dp))
                KeyValue("تحقق بطريقتين", if (verdict.ok) "✓ ${verdict.detail}" else "✗ ${verdict.detail}")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "ملاحظة أمانة: Baillie–PSW احتمالي وليس برهاناً؛ Pocklington برهان حتمي عند تحقق F > √n.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    SectionCard(title = "λ(N) ← العاملان (اختبار النعومة)") {
        var smooth by remember { mutableStateOf<com.mathmaster.engine.LambdaAttack.SmoothFit?>(null) }
        var recL by remember { mutableStateOf<com.mathmaster.engine.LambdaAttack.Recovery?>(null) }
        var recP by remember { mutableStateOf<com.mathmaster.engine.LambdaAttack.Recovery?>(null) }
        var running by remember { mutableStateOf(false) }
        val scope2 = rememberCoroutineScope()
        Text(
            "λ(N) = lcm(p−1, q−1) عدد زوجي وعادةً سلس: عواملُه الأولية صغيرة، فيُحلل في أجزاء من الثانية على الهاتف. " +
                "وهذا بالضبط سبب ما يبدو «تحليلاً خارقاً»: العدد المحلَّل هو λ لا N. ومن يملك λ يستعيد p و q فوراً لأن p−1 و q−1 قاسمان لـλ.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Button(
            enabled = constants != null && n != null && !running,
            onClick = {
                val c = constants
                val modulus = n
                if (c != null && modulus != null) {
                    running = true
                    scope2.launch {
                        val fit = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.LambdaAttack.factorSmooth(c.lambda, 8_000)
                        }
                        val rl = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.LambdaAttack.fromLambda(modulus, c.lambda, 6_000)
                        }
                        val rp = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.LambdaAttack.fromPhi(modulus, c.phi)
                        }
                        smooth = fit
                        recL = rl
                        recP = rp
                        running = false
                    }
                }
            }
        ) { Text(if (running) "…" else "حلّل λ(N) واستعد p, q") }
        val fit = smooth
        if (fit != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "λ = ${com.mathmaster.engine.LambdaAttack.render(fit)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
            )
            KeyValue("عوامل متميزة", "${fit.distinctPrimes}")
            KeyValue("أكبر عامل أولي", "${fit.largestBits} بت")
            KeyValue("زمن التحليل", "${fit.millis} ms")
            KeyValue("الوسيلة", fit.method)
            Text(fit.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        recL?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text("من λ: ${r.method}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("قواسم فُحصت", "${r.candidates}")
            KeyValue("الزمن", "${r.millis} ms")
            r.p?.let { KeyValue("p", it.toString()) }
            r.q?.let { KeyValue("q", it.toString()) }
            KeyValue("p·q = N", if (r.success) "✓" else "✗")
        }
        recP?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text("من φ: ${r.method}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("الزمن", "${r.millis} ms")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "حدّ الأمانة: هذه الطرق تبدأ من λ أو φ، وهما سرّان من المفتاح؛ استخراجهما من N وحدها يعادل تحليل N. " +
                "أما N نفسه (195 بت) فمحرّك HGS يصرّح بأنه لا يحلله على الهاتف.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Classical RSA attacks ported from the web lab (rsa500PlusAttacks.ts,
 * universalExponentEngine.ts) and re-checked on the device.
 *
 * Nothing here is a sieving breakthrough: Wiener needs a small d, batch GCD needs
 * a shared prime, Lehman needs the factors within N^(1/3), p−1 needs a smooth
 * p−1, and Coppersmith needs the high bits of a factor.  Each panel states its
 * precondition, and each result is verified by p·q = N before it is shown.
 */
@Composable
fun AttacksTab(n: BigInteger?) {
    val scope = rememberCoroutineScope()

    var eText by remember { mutableStateOf("65537") }
    var wiener by remember { mutableStateOf<com.mathmaster.engine.Wiener.Result?>(null) }

    var hintText by remember { mutableStateOf("") }
    var unknownBits by remember { mutableStateOf("20") }
    var coppersmith by remember { mutableStateOf<com.mathmaster.engine.Coppersmith.Result?>(null) }

    var batchText by remember { mutableStateOf("") }
    var batch by remember { mutableStateOf<com.mathmaster.engine.BatchGcd.Result?>(null) }

    var b1Text by remember { mutableStateOf("100000") }
    var pm1 by remember { mutableStateOf<com.mathmaster.engine.Pm1.Result?>(null) }
    var lehman by remember { mutableStateOf<com.mathmaster.engine.Lehman.Result?>(null) }
    var busy by remember { mutableStateOf("") }

    SectionCard(title = "هجمات RSA — Wiener · Coppersmith/LLL · GCD جماعي · Lehman · p−1") {
        Text(
            "كل زر يشغّل الخوارزمية على الجهاز ويقيس زمنها. الشرط المسبق مكتوب لكل هجمة؛ ومن دون تحقّق p·q = N لا يُعلن نجاح.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        ExprField(label = "e", value = eText, onValueChange = { eText = it }, helper = n?.let { "N = $it" })
        Spacer(Modifier.height(6.dp))
        Button(
            enabled = n != null && busy.isEmpty(),
            onClick = {
                val modulus = n ?: return@Button
                val exponent = eText.trim().toBigIntegerOrNull() ?: return@Button
                busy = "wiener"
                scope.launch {
                    val result = kotlinx.coroutines.withContext(Dispatchers.Default) {
                        com.mathmaster.engine.Wiener.attack(modulus, exponent)
                    }
                    wiener = result
                    busy = ""
                }
            }
        ) { Text(if (busy == "wiener") "…" else "Wiener — d صغير") }
        wiener?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("تقاربات", "${r.convergents}")
            KeyValue("الزمن", "${r.millis} ms")
            if (r.verified) {
                KeyValue("d", r.d.toString())
                KeyValue("p", r.p.toString())
                KeyValue("q", r.q.toString())
            }
        }
    }

    SectionCard(title = "Coppersmith + LLL — استعادة عامل من بتاته العليا") {
        Text(
            "ألصق الجزء العلوي المعروف من p (الببتات السفلية أصفار) وعدد البتات المجهولة u. " +
                "الحد النظري u ≲ log₂(N)/2 × عُشر؛ عملياً يعمل حتى X ≈ N^(1/4) مع بُعد 4×4 أو 6×6.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        ExprField(label = "p̂ (بتات p العليا)", value = hintText, onValueChange = { hintText = it }, minLines = 2, singleLine = false)
        Spacer(Modifier.height(6.dp))
        ExprField(label = "u (بتات مجهولة)", value = unknownBits, onValueChange = { unknownBits = it })
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = n != null && busy.isEmpty(),
                onClick = {
                    val modulus = n ?: return@Button
                    val hint = hintText.trim().toBigIntegerOrNull() ?: return@Button
                    val u = unknownBits.trim().toIntOrNull() ?: return@Button
                    busy = "copper"
                    scope.launch {
                        val result = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.Coppersmith.knownHighBits(modulus, hint, u, 12_000)
                        }
                        coppersmith = result
                        busy = ""
                    }
                }
            ) { Text(if (busy == "copper") "…" else "Coppersmith") }
            OutlinedButton(
                enabled = n != null && busy.isEmpty(),
                onClick = {
                    val modulus = n
                    if (modulus != null) {
                        val hint = hintText.trim().toBigIntegerOrNull() ?: hintOrNull(modulus)
                        if (hint != null) hintText = hint.toString()
                    }
                }
            ) { Text("اقترح p̂ من N") }
        }
        coppersmith?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("m × t", "${r.m} × ${r.t}")
            KeyValue("أبعاد الشبيكة", "${r.dimension}×${r.dimension}")
            KeyValue("عدد التبديلات (LLL)", "${r.swaps}")
            KeyValue("الزمن", "${r.millis} ms")
            if (r.success) {
                KeyValue("p", r.p.toString())
                KeyValue("q", r.q.toString())
            }
        }
    }

    SectionCard(title = "GCD جماعي — عامل مشترك بين مُدخلات") {
        Text(
            "ألصق مُدخلاً في كل سطر (N₁, N₂, …). تُحسب ∏ N ÷ Nᵢ ثم gcd — أي عامل أولي مشترك يظهر فوراً حتى لو كان كل مُدخل بلا تحليل.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        ExprField(label = "قائمة N", value = batchText, onValueChange = { batchText = it }, singleLine = false, minLines = 4)
        Spacer(Modifier.height(6.dp))
        Button(
            enabled = busy.isEmpty(),
            onClick = {
                val values = batchText.split('\n', ',', ' ')
                    .mapNotNull { it.trim().toBigIntegerOrNull() }
                if (values.size < 2) return@Button
                busy = "batch"
                scope.launch {
                    val result = kotlinx.coroutines.withContext(Dispatchers.Default) {
                        com.mathmaster.engine.BatchGcd.scan(values, 8_000)
                    }
                    batch = result
                    busy = ""
                }
            }
        ) { Text(if (busy == "batch") "…" else "افحص العوامل المشتركة") }
        batch?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("الزمن", "${r.millis} ms")
            r.hits.forEach { hit -> KeyValue("N${hit.i} ∩ N${hit.j}", hit.factor.toString()) }
        }
    }

    SectionCard(title = "Lehman و p−1") {
        Text(
            "Lehman يفصل في نحو N^(1/3) خطوة (أفضل من Fermat عند تَباعد العوامل)؛ وp−1 ينجح حين تكون p−1 ناعمة حتى الحد B1.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        ExprField(label = "B1", value = b1Text, onValueChange = { b1Text = it })
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = n != null && busy.isEmpty(),
                onClick = {
                    val modulus = n ?: return@Button
                    busy = "lehman"
                    scope.launch {
                        val result = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.Lehman.factor(modulus, 8_000)
                        }
                        lehman = result
                        busy = ""
                    }
                }
            ) { Text(if (busy == "lehman") "…" else "Lehman") }
            Button(
                enabled = n != null && busy.isEmpty(),
                onClick = {
                    val modulus = n ?: return@Button
                    val b1 = b1Text.trim().toIntOrNull() ?: 100_000
                    busy = "pm1"
                    scope.launch {
                        val result = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            com.mathmaster.engine.Pm1.factor(modulus, b1, 10_000)
                        }
                        pm1 = result
                        busy = ""
                    }
                }
            ) { Text(if (busy == "pm1") "…" else "p−1") }
        }
        lehman?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("تكرارات", "${r.iterations}")
            KeyValue("الزمن", "${r.millis} ms")
            r.factor?.let { KeyValue("عامل", it.toString()) }
        }
        pm1?.let { r ->
            Spacer(Modifier.height(6.dp))
            Text(r.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KeyValue("B1", "${r.b1}")
            KeyValue("أعداد أولية مستخدمة", "${r.primesUsed}")
            KeyValue("الزمن", "${r.millis} ms")
            r.factor?.let { KeyValue("عامل", it.toString()) }
        }
    }
}

/** Rough starting hint: the integer just below √N. */
private fun hintOrNull(n: BigInteger): BigInteger? {
    if (n < BigInteger.valueOf(4)) return null
    return com.mathmaster.engine.NumberTheory.isqrt(n)
}
