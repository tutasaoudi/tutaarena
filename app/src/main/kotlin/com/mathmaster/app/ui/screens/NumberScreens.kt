package com.mathmaster.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.MainViewModel
import com.mathmaster.app.ui.components.ExprField
import com.mathmaster.app.ui.components.ResultSection
import com.mathmaster.app.ui.components.ScreenScaffold
import com.mathmaster.app.ui.components.SectionCard
import com.mathmaster.engine.NumberTheory
import com.mathmaster.engine.SolveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Developer credit shown across the app. */
object Credits {
    const val NAME_LATIN = "Mohamed Saoudi"
    const val PHONE = "00213657348908"
    const val REPO = "https://github.com/drsaoudimo/Dudhhddhdh"
}

private val MODE_KEYS = listOf("factorize", "primality", "divisors", "gcd_lcm", "next_prime")

@Composable
fun NumbersScreen(vm: MainViewModel, onBack: () -> Unit) {
    var mode by remember { mutableStateOf(0) }
    var input by remember { mutableStateOf("360") }
    var result by remember { mutableStateOf<SolveResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val compute: () -> Unit = {
        if (!busy) {
            busy = true
            scope.launch {
                val outcome = withContext(Dispatchers.Default) {
                    when (mode) {
                        0 -> NumberTheory.analyze(input)
                        1 -> NumberTheory.checkPrimality(input)
                        2 -> NumberTheory.divisorsReport(input)
                        3 -> NumberTheory.gcdLcmReport(input)
                        else -> NumberTheory.neighboursReport(input)
                    }
                }
                result = outcome
                busy = false
            }
        }
    }

    ScreenScaffold(title = tr("sec_numbers"), subtitle = tr("number_hint"), onBack = onBack) {
        SectionCard {
            ExprField(
                label = tr("input"),
                value = input,
                onValueChange = { input = it },
                helper = tr("number_hint"),
                placeholder = "360"
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MODE_KEYS.forEachIndexed { index, key ->
                    FilterChip(
                        selected = mode == index,
                        onClick = { mode = index; result = null },
                        label = { Text(tr(key), style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "360", "97", "1234567890", "600851475143",
                    "1000000007", "2305843009213693951"
                ).forEach { sample ->
                    AssistChip(
                        onClick = { input = sample },
                        label = {
                            Text(
                                sample,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = compute,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(tr("calculate"))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                tr("algorithms_credit"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        ResultSection(
            vm = vm,
            sectionKey = "numbers",
            input = input,
            result = result
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }
    val developerName = tr("developer_name")

    ScreenScaffold(title = tr("sec_about"), subtitle = tr("app"), onBack = onBack) {
        SectionCard(title = tr("app")) {
            Text(
                tr("tagline"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                tr("about_body"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "${tr("version")}: $version",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("developer")) {
            Text(
                developerName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            if (developerName != Credits.NAME_LATIN) {
                Text(
                    Credits.NAME_LATIN,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${tr("phone")}: ${Credits.PHONE}",
                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Credits.PHONE}")))
                        } catch (_: Exception) {
                        }
                    },
                    label = { Text(tr("phone")) },
                    leadingIcon = {
                        Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
                Spacer(Modifier.width(8.dp))
                AssistChip(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Credits.REPO)))
                        } catch (_: Exception) {
                        }
                    },
                    label = { Text("Dudhhddhdh") },
                    leadingIcon = {
                        Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("algorithms_credit").take(28)) {
            Text(
                tr("algorithms_credit"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "trial division · Miller–Rabin · Fermat · Pollard p−1 · Pollard rho (Brent) · CFRAC",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        Spacer(Modifier.height(10.dp))
        SectionCard(title = tr("engine_note")) {
            Text(
                tr("engine_note"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "github.com/tutasaoudi/tutaarena",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
