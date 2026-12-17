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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.engine.Ecm
import com.mathmaster.engine.FactorLab
import com.mathmaster.engine.Heartbeat
import com.mathmaster.engine.NumberTheory
import com.mathmaster.engine.Pem
import com.mathmaster.engine.RsaChallenges
import com.mathmaster.engine.Snfs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigInteger
import java.util.Locale
import java.util.Random

private val TAB_LABELS = listOf(
    "chronos_analyzer",
    "HGS",
    "chronos_matrix",
    "chronos_zeta",
    "CMVE",
    "chronos_challenges",
    "chronos_params",
    "chronos_workers",
    "chronos_attacks"
)

/**
 * The Chronos v4 lab screen.
 *
 * Everything shown here comes from a run on the device.  When a measurement has
 * not been taken the panel says so instead of printing a placeholder.
 */
@Composable
fun ChronosScreen(onBack: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    var input by remember { mutableStateOf("1000036000099") }
    var threadSel by remember { mutableStateOf(0) }
    var strategyIdx by remember { mutableStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf<FactorLab.Outcome?>(null) }
    var baseline by remember { mutableStateOf<NumberTheory.Decomposition?>(null) }
    var ecmOnly by remember { mutableStateOf<Ecm.CurveOutcome?>(null) }
    var ecmDone by remember { mutableStateOf(0) }
    var log by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var pemText by remember { mutableStateOf("") }
    var pemInfo by remember { mutableStateOf<String?>(null) }
    var verifyText by remember { mutableStateOf("") }
    var verifyMsg by remember { mutableStateOf<String?>(null) }
    var verifyOk by remember { mutableStateOf<Boolean?>(null) }

    val scope = rememberCoroutineScope()
    val cores = remember { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }
    val threads = if (threadSel == 0) cores else threadSel
    val runningLabel = tr("chronos_running")

    val invalidText = tr("chronos_invalid")
    val elapsedLabel = tr("chronos_elapsed")
    val completeLabel = tr("chronos_completeres")
    val partialLabel = tr("chronos_partialres")
    val curvesLabel = tr("chronos_curves")
    val stage1Label = tr("chronos_stage1")
    val noFactorLabel = tr("chronos_nofactor")
    val ecmOnlyLabel = tr("chronos_ecm_only")
    val fullButton = tr("chronos_run")
    val workerButton = tr("chronos_workers_only")

    fun parseInput(): BigInteger? = try {
        val cleaned = input.trim().replace("_", "").replace(" ", "")
        val value = BigInteger(cleaned)
        if (value.signum() <= 0) null else value
    } catch (_: Exception) {
        null
    }

    val pemMissing = tr("chronos_verify_fail")
    val bitsLabel = tr("chronos_bits")
    val verifiedText = tr("chronos_verified")

    val parsePem: () -> Unit = {
        val key = Pem.parse(pemText)
        if (key == null) {
            pemInfo = "PEM/DER: $pemMissing"
        } else {
            input = key.modulus.toString()
            pemInfo = "${key.container} · N = ${key.modulus.bitLength()} $bitsLabel · e = ${key.exponent}"
        }
    }

    val doVerify: () -> Unit = {
        val n = parseInput()
        val pair = splitFactors(verifyText)
        if (n == null || pair == null) {
            verifyOk = null
            verifyMsg = "$pemMissing (n أو p,q)"
        } else {
            val (p, q) = pair
            val productOk = p.multiply(q) == n
            val pPrime = NumberTheory.isPrime(p)
            val qPrime = NumberTheory.isPrime(q)
            val good = productOk && pPrime && qPrime
            verifyOk = good
            verifyMsg = if (good) verifiedText
            else "$pemMissing · p·q${if (productOk) "=N" else "≠N"} · π(p)${if (pPrime) "✓" else "✗"} · π(q)${if (qPrime) "✓" else "✗"}"
        }
    }

    fun strategy(): FactorLab.Strategy = when (strategyIdx) {
        0 -> FactorLab.Strategy.QUICK
        2 -> FactorLab.Strategy.DEEP
        else -> FactorLab.Strategy.BALANCED
    }

    val runFull: () -> Unit = {
        val n = parseInput()
        if (n == null) {
            error = invalidText
        } else if (!busy) {
            busy = true
            error = null
            outcome = null
            baseline = null
            ecmOnly = null
            ecmDone = 0
            log = emptyList()
            phase = runningLabel
            scope.launch {
                val started = System.currentTimeMillis()
                val result = withContext(Dispatchers.Default) {
                    FactorLab.run(n, strategy(), threads, budgetFor(strategy())) { p ->
                        phase = "${p.stage} · ${p.detail}"
                    }
                }
                val base = withContext(Dispatchers.Default) {
                    NumberTheory.factorize(n, budgetFor(strategy()))
                }
                baseline = base
                outcome = result
                val lines = result.log.map { e ->
                    val tag = if (e.millis > 0) " · ${e.millis} ms" else ""
                    "[${e.method}] ${e.message}$tag"
                } + "$elapsedLabel: ${System.currentTimeMillis() - started} ms"
                log = lines
                phase = if (result.complete) completeLabel else partialLabel
                busy = false
            }
        }
    }

    val runWorkers: () -> Unit = {
        val n = parseInput()
        if (n == null) {
            error = invalidText
        } else if (!busy) {
            busy = true
            error = null
            ecmOnly = null
            ecmDone = 0
            outcome = null
            baseline = null
            log = emptyList()
            phase = runningLabel
            scope.launch {
                val started = System.currentTimeMillis()
                val curves = if (threads >= 4) 24 else 8
                val result = withContext(Dispatchers.Default) {
                    Ecm.factor(
                        n, curves, Ecm.recommendedB1(n.bitLength()), threads,
                        System.currentTimeMillis() + 15_000
                    ) { done -> ecmDone = done }
                }
                ecmOnly = result
                log = listOf(
                    "[ECM] $curvesLabel: ${result.curves} · B1=${result.b1} ($stage1Label)",
                    "[ECM] ${result.stage1PrimeCount} primes · ${result.millis} ms",
                    if (result.factor != null) "[ECM] factor = ${result.factor}"
                    else "[ECM] $noFactorLabel",
                    "$elapsedLabel: ${System.currentTimeMillis() - started} ms"
                )
                phase = ecmOnlyLabel
                busy = false
            }
        }
    }

    ScreenScaffold(title = tr("sec_chronos"), subtitle = tr("chronos_sub"), onBack = onBack) {
        SectionCard {
            ExprField(
                label = tr("input"),
                value = input,
                onValueChange = { input = it },
                helper = "n = p · q",
                placeholder = "1000036000099"
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(
                    onClick = {
                        val random = Random(System.nanoTime())
                        fun prime(): BigInteger {
                            var candidate = BigInteger(38, random).setBit(37).setBit(36)
                            candidate = candidate.nextProbablePrime()
                            return candidate
                        }
                        val p = prime()
                        var q = prime()
                        while (q == p) q = prime()
                        input = p.multiply(q).toString()
                    },
                    label = { Text(tr("chronos_random"), style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
                AssistChip(
                    onClick = {
                        input = "25345924542096859410889582407385856782286168978105125446929"
                    },
                    label = {
                        Text(
                            "N 195-bit (المخطوطة)",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
                listOf(0, 1, 2).forEach { index ->
                    FilterChip(
                        selected = strategyIdx == index,
                        onClick = { strategyIdx = index },
                        label = {
                            Text(
                                tr(listOf("strategy_quick", "strategy_balanced", "strategy_deep")[index]),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${tr("chronos_threads")}: ",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0, 1, 2, 4, 8).forEach { option ->
                        FilterChip(
                            selected = threadSel == option,
                            onClick = { threadSel = option },
                            label = {
                                Text(
                                    if (option == 0) "${tr("chronos_auto")} ($cores)" else "${option} W",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = runFull,
                    modifier = Modifier.weight(1f),
                    enabled = !busy
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(fullButton, style = MaterialTheme.typography.labelMedium, maxLines = 2)
                }
                OutlinedButton(
                    onClick = runWorkers,
                    modifier = Modifier.weight(1f),
                    enabled = !busy
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(workerButton, style = MaterialTheme.typography.labelMedium, maxLines = 2)
                }
            }
            if (phase.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${tr("chronos_phase")}: $phase",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TAB_LABELS.forEachIndexed { index, key ->
                FilterChip(
                    selected = tab == index,
                    onClick = { tab = index },
                    label = {
                        Text(
                            if (key == "HGS" || key == "CMVE") key else tr(key),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (tab == 0) {
            PemPanel(pemText, { pemText = it }, pemInfo, parsePem)
            Spacer(Modifier.height(10.dp))
            VerifyPanel(parseInput(), verifyText, { verifyText = it }, verifyMsg, verifyOk, doVerify)
            Spacer(Modifier.height(10.dp))
            AnalyzerTab(outcome, baseline, ecmOnly, ecmDone, threads, busy)
        } else if (tab == 1) {
            HgsTab(parseInput(), threads)
        } else if (tab == 2) {
            MatrixTab(outcome)
        } else if (tab == 3) {
            ZetaTab()
        } else if (tab == 4) {
            CmveTab(parseInput(), threads)
        } else if (tab == 5) {
            ChallengeTab { chosen ->
                input = chosen.toString()
                tab = 0
            }
        } else if (tab == 6) {
            ParamsTab(parseInput(), threads)
        } else if (tab == 7) {
            WorkersTab(
                cores = cores,
                threads = threads,
                ecmOnly = ecmOnly,
                ecmDone = ecmDone,
                log = log,
                outcome = outcome,
                busy = busy
            )
        } else {
            AttacksTab(parseInput())
        }
        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("chronos_notes")) {
            Text(
                tr("chronos_honesty"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun budgetFor(strategy: FactorLab.Strategy): Long = when (strategy) {
    FactorLab.Strategy.QUICK -> 4_000
    FactorLab.Strategy.BALANCED -> 12_000
    FactorLab.Strategy.DEEP -> 25_000
}

@Composable
private fun AnalyzerTab(
    outcome: FactorLab.Outcome?,
    baseline: NumberTheory.Decomposition?,
    ecmOnly: Ecm.CurveOutcome?,
    ecmDone: Int,
    threads: Int,
    busy: Boolean
) {
    if (outcome == null) {
        SectionCard(title = tr("chronos_nomeasure")) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (ecmOnly != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "${tr("chronos_curves")}: ${ecmOnly.curves} · B1 = ${ecmOnly.b1} · ${ecmOnly.millis} ms",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "W = $threads · ${tr("chronos_split")}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {

    SectionCard(title = if (outcome.complete) tr("chronos_completeres") else tr("chronos_partialres")) {
        Text(
            text = outcome.factors.joinToString(" × ") { f ->
                if (f.exponent > 1) "${f.prime}^${f.exponent}" else f.prime.toString()
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(6.dp))
        val product = NumberTheory.product(outcome.factors)
        val verified = product == outcome.n
        Text(
            "n = ${outcome.n.bitLength()} ${tr("chronos_bits")} · ${outcome.millis} ms · " +
                (if (verified) "P = N ✓" else "P ≠ N ✗"),
            style = MaterialTheme.typography.labelSmall,
            color = if (verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(6.dp))
        Text(
            outcome.factors.joinToString("  ·  ") { f -> f.method },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Spacer(Modifier.height(10.dp))
    val qs = outcome.qs
    SectionCard(title = tr("chronos_relations")) {
        if (qs == null) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            StatRow(tr("chronos_full"), qs.fullRelations.toString())
            StatRow(tr("chronos_partial"), qs.partialRelations.toString())
            StatRow(tr("chronos_combined"), qs.combinedRelations.toString())
            StatRow(tr("chronos_deps"), qs.dependencies.toString())
            StatRow(tr("chronos_la"), qs.linearAlgebra)
            StatRow(tr("chronos_spectral"), if (qs.spectral != null) "Spectral.Summary" else tr("chronos_none"))
            qs.spectral?.let { s ->
                StatRow("λ₁", String.format(Locale.US, "%.4f", s.topEigenvalue))
                StatRow(tr("chronos_rank1"), String.format(Locale.US, "%.2f%%", s.rank1Energy * 100))
                StatRow(tr("chronos_trace"), String.format(Locale.US, "%.1f", s.trace))
                StatRow("rows × cols", "${s.rows} × ${s.columns}")
                StatRow("mean weight", String.format(Locale.US, "%.2f", s.meanRowWeight))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                qs.note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_heartbeat")) {
        val table = qs?.heartbeat
        if (table == null) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            HeartbeatBars(table)
            Spacer(Modifier.height(8.dp))
            StatRow(tr("chronos_rank1"), String.format(Locale.US, "%.2f%%", table.rank1Energy * 100))
            StatRow("split-half r", String.format(Locale.US, "%.3f", table.splitHalf))
            StatRow("leave-one-out (1−r)", String.format(Locale.US, "%.3f", table.leaveOneOut))
            StatRow("rank-1 residual", String.format(Locale.US, "%.3f", table.reconstructionError))
            Text(
                table.note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_bench")) {
        val base = baseline
        if (base == null) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            StatRow(tr("chronos_vanilla"), "${base.millis} ms · " + if (base.complete) "✓" else "✗")
            StatRow(tr("chronos_v4"), "${outcome.millis} ms · " + if (outcome.complete) "✓" else "✗")
            if (base.complete && outcome.complete && outcome.millis > 0) {
                val ratio = base.millis.toDouble() / outcome.millis.toDouble()
                StatRow(tr("chronos_speedup"), String.format(Locale.US, "%.2f×", ratio))
            } else {
                StatRow(tr("chronos_speedup"), tr("chronos_nomeasure"))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "threads = $threads · " + tr("chronos_split"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_pipeline")) {
        if (outcome.log.isEmpty()) {
            Text(tr("chronos_nomeasure"), style = MaterialTheme.typography.labelSmall)
        } else {
            outcome.log.forEach { entry ->
                Text(
                    "[${entry.method}] ${entry.message} · ${entry.millis} ms",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(vertical = 1.dp)
                )
            }
        }
        if (busy) {
            Spacer(Modifier.height(4.dp))
            Text(tr("chronos_running"), style = MaterialTheme.typography.labelSmall)
        }
    }
    }
}

@Composable
private fun ChallengeTab(onPick: (BigInteger) -> Unit) {
    SectionCard(title = tr("chronos_catalogue")) {
        Text(
            "116 · 140 · 196 · 196-unbalanced · 200 · 256 · 384 · 512",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        RsaChallenges.ALL.forEach { challenge ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(RsaChallenges.generate(challenge)) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        challenge.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "seed: ${challenge.id} · p ≈ ${challenge.smallFactorBits} ${tr("chronos_bits")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    tr("chronos_load"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            tr("chronos_params_hint"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ParamsTab(n: BigInteger?, threads: Int) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val special = n?.let { Snfs.detect(it) }
    SectionCard(title = tr("chronos_snfs")) {
        if (n == null) {
            Text(
                tr("chronos_invalid"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        } else if (special == null) {
            Text(tr("chronos_snfs_none"), style = MaterialTheme.typography.labelSmall)
        } else {
            Text(
                "n = ${special.base}^${special.exponent} " +
                    (if (special.offset.signum() < 0) "−" else "+") + " ${special.offset.abs()}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (special.isSpecial) "SNFS candidate ✓" else "near-power (offset > 1000)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_gnfs")) {
        if (n == null) {
            Text(tr("chronos_invalid"), style = MaterialTheme.typography.labelSmall)
        } else {
            val params = Snfs.params(n)
            StatRow("type", params.type)
            StatRow("deg", params.degree.toString())
            StatRow("lim0 / lim1", "${params.lim0} / ${params.lim1}")
            StatRow("lpb0 / lpb1", "2^${params.lpb0} / 2^${params.lpb1}")
            StatRow("mfb0 / mfb1", "${params.mfb0} / ${params.mfb1}")
            StatRow("λ", params.lambda.toString())
            Spacer(Modifier.height(8.dp))
            val text = Snfs.cadoParamsText(n, threads, special)
            Text(
                text,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(text))
                        copied = true
                    }
                ) { Text(if (copied) tr("chronos_copied") else tr("chronos_copy")) }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                tr("chronos_params_hint"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WorkersTab(
    cores: Int,
    threads: Int,
    ecmOnly: Ecm.CurveOutcome?,
    ecmDone: Int,
    log: List<String>,
    outcome: FactorLab.Outcome?,
    busy: Boolean
) {
    SectionCard(title = tr("chronos_workers")) {
        StatRow(tr("chronos_cores"), cores.toString())
        StatRow(tr("chronos_threads"), threads.toString())
        StatRow(tr("chronos_split"), if (busy) tr("chronos_running") else tr("chronos_idle"))
        Spacer(Modifier.height(6.dp))
        val ecmWorkers = (threads * 1 + 9) / 10
        for (i in 0 until threads.coerceAtMost(8)) {
            val role = if (i < ecmWorkers) "ECM" else "SIQS"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            if (busy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(4.dp)
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "W$i · $role",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (busy) tr("chronos_running") else tr("chronos_idle"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_ecm")) {
        val ecm = ecmOnly
        if (ecm == null) {
            Text(
                if (ecmDone > 0) "${tr("chronos_curves")}: $ecmDone" else tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            StatRow(tr("chronos_curves"), ecm.curves.toString())
            StatRow("B1", ecm.b1.toString())
            StatRow("stage-1 primes", ecm.stage1PrimeCount.toString())
            StatRow(tr("chronos_elapsed"), "${ecm.millis} ms")
            StatRow(tr("chronos_stage1"), if (ecm.factor != null) "${ecm.factor}" else tr("chronos_nofactor"))
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_relations")) {
        val qs = outcome?.qs
        if (qs == null) {
            Text(
                tr("chronos_nomeasure"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            KeyValue("QR base / target", "${qs.factorBaseSize} / ${qs.fullRelations + qs.combinedRelations}")
            KeyValue(tr("chronos_full"), qs.fullRelations.toString())
            KeyValue("1LP collisions", qs.partialRelations.toString())
            KeyValue(tr("chronos_combined"), qs.combinedRelations.toString())
            KeyValue("Block Wiedemann passes", "0 — ${tr("chronos_bw_honest").take(24)}…")
            KeyValue("Krylov iterations", "0 — ${tr("chronos_nomeasure")}")
            KeyValue(tr("chronos_la"), qs.linearAlgebra)
        }
    }

    Spacer(Modifier.height(10.dp))
    SectionCard(title = tr("chronos_pipeline")) {
        val lines = if (log.isNotEmpty()) log else outcome?.log?.map { "[${it.method}] ${it.message} · ${it.millis} ms" } ?: emptyList()
        if (lines.isEmpty()) {
            Text(tr("chronos_nomeasure"), style = MaterialTheme.typography.labelSmall)
        } else {
            lines.forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun HeartbeatBars(table: Heartbeat.Table) {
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
                modifier = Modifier.width(30.dp)
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(10.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                row.forEach { value ->
                    val alpha = (0.08 + value * 1.6).coerceIn(0.05, 1.0).toFloat()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = alpha),
                                RoundedCornerShape(2.dp)
                            )
                    )
                }
            }
            Text(
                String.format(Locale.US, "%.2f", row.average()),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.width(40.dp)
            )
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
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
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
