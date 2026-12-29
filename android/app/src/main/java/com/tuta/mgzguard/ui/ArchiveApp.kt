package com.tuta.mgzguard.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tuta.mgzguard.BuildConfig
import com.tuta.mgzguard.core.MgzFormat
import com.tuta.mgzguard.core.MgzPacker
import com.tuta.mgzguard.core.MgzUnpacker
import com.tuta.mgzguard.platform.ArchiveProbe
import com.tuta.mgzguard.platform.SafSupport
import com.tuta.mgzguard.platform.SelectedFile
import com.tuta.mgzguard.platform.TreeSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private val LEVELS = listOf(
    0 to "تخزين",
    1 to "سريع",
    6 to "متوازن",
    9 to "أقصى",
)

private data class WorkProgress(val done: Long, val total: Long) {
    val fraction: Float? = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

private data class PackOutcome(
    val name: String,
    val uri: Uri,
    val result: MgzPacker.Result,
)

private data class ExtractOutcome(
    val entries: Int,
    val bytes: Long,
    val encrypted: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveApp() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    Surface(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("MGZ Guard", fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "ضغط الملفات وحمايتها بكلمة سر",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        text = { Text("ضغط وحماية") },
                        icon = { Icon(Icons.Filled.Archive, contentDescription = null) },
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text("فك الضغط") },
                        icon = { Icon(Icons.Filled.FolderZip, contentDescription = null) },
                    )
                }
                if (tab == 0) {
                    CompressScreen(snackbar)
                } else {
                    ExtractScreen(snackbar)
                }
            }
        }
    }
}

@Composable
private fun CompressScreen(snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selected by remember { mutableStateOf<List<SelectedFile>>(emptyList()) }
    var level by rememberSaveable { mutableIntStateOf(6) }
    var protected by rememberSaveable { mutableStateOf(true) }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<WorkProgress?>(null) }
    var outcome by remember { mutableStateOf<PackOutcome?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    val pickFiles = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val described = uris.map { SafSupport.describe(context, it) }
            selected = (selected + described).distinctBy { it.uri }
            outcome = null
            failure = null
        }
    }

    val createArchive = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { target: Uri? ->
        if (target == null || selected.isEmpty()) {
            return@rememberLauncherForActivityResult
        }
        val sources = selected.map { it.source(context) }
        val secret = if (protected) password.toCharArray() else null
        val chosenLevel = level
        running = true
        outcome = null
        failure = null
        progress = WorkProgress(0L, sources.sumOf { it.size })
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val stream = SafSupport.createDocument(context, target)
                    stream.use { output ->
                        MgzPacker.pack(
                            sources = sources,
                            output = output,
                            options = MgzPacker.Options(level = chosenLevel, password = secret),
                            onProgress = { done, total -> progress = WorkProgress(done, total) },
                        )
                    }
                }
            }
            running = false
            progress = null
            result.fold(
                onSuccess = { packed ->
                    outcome = PackOutcome(
                        name = SafSupport.describe(context, target).name,
                        uri = target,
                        result = packed,
                    )
                },
                onFailure = { error ->
                    SafSupport.discard(context, target)
                    failure = error.message ?: error.javaClass.simpleName
                    snackbar.showSnackbar("تعذّر إنشاء الأرشيف")
                },
            )
        }
    }

    val totalBytes = selected.sumOf { maxOf(0L, it.size) }
    val passwordProblem = when {
        !protected -> null
        password.isEmpty() -> "كلمة السر مطلوبة"
        password.length < 8 -> "استعمل 8 أحرف على الأقل"
        password != confirmation -> "الكلمتان غير متطابقتين"
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle("١. الملفات", Icons.Filled.InsertDriveFile)
                Spacer(Modifier.height(8.dp))
                if (selected.isEmpty()) {
                    Text(
                        text = "لم تختر أي ملف بعد.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        text = "${selected.size} ملف • ${formatBytes(totalBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    selected.take(6).forEach { file ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.InsertDriveFile,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (file.size >= 0) formatBytes(file.size) else "؟",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(onClick = { selected = selected - file }) { Text("إزالة") }
                        }
                    }
                    if (selected.size > 6) {
                        Text(
                            text = "و${selected.size - 6} ملف آخر…",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pickFiles.launch(arrayOf("*/*")) },
                        enabled = !running,
                    ) { Text("اختيار ملفات") }
                    if (selected.isNotEmpty()) {
                        TextButton(onClick = { selected = emptyList() }, enabled = !running) {
                            Text("تفريغ القائمة")
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle("٢. مستوى الضغط", Icons.Filled.Archive)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LEVELS.forEach { (value, label) ->
                        FilterChip(
                            selected = level == value,
                            onClick = { level = value },
                            enabled = !running,
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when (level) {
                        0 -> "بدون ضغط فعلي: أسرع نتيجة وأكبر حجم."
                        1 -> "ضغط سريع للملفات الكبيرة."
                        9 -> "أقصى ضغط: أصغر حجم وأبطأ معالجة."
                        else -> "توازن جيد بين الحجم والسرعة."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle("٣. الحماية بكلمة سر", Icons.Filled.Lock)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = protected,
                        onClick = { protected = !protected },
                        enabled = !running,
                        label = { Text(if (protected) "محمي بكلمة سر" else "بدون كلمة سر (ZIP عادي)") },
                        leadingIcon = {
                            Icon(
                                if (protected) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (protected) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("كلمة السر") },
                        singleLine = true,
                        enabled = !running,
                        visualTransformation = if (revealed) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { revealed = !revealed }) {
                                Icon(
                                    if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it },
                        label = { Text("تأكيد كلمة السر") },
                        singleLine = true,
                        enabled = !running,
                        isError = confirmation.isNotEmpty() && confirmation != password,
                        visualTransformation = if (revealed) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    PasswordStrength(password)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "التشفير: AES-256-CTR مع مصادقة HMAC-SHA256، ومفتاح مشتق بـ " +
                            "PBKDF2-HMAC-SHA256 (${MgzFormat.DEFAULT_ITERATIONS} دورة) وملح عشوائي.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (protected) {
                        "سيُحفظ الملف بصيغة .mgz — لا يمكن فتحه بدون كلمة السر."
                    } else {
                        "سيُحفظ ملف ZIP قياسي يمكن فتحه على أي جهاز."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (running) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("جارٍ إنشاء الأرشيف…", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    val current = progress
                    if (current?.fraction != null) {
                        LinearProgressIndicator(
                            progress = { current.fraction ?: 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${(current.fraction * 100).toInt()}% • ${formatBytes(current.done)} / ${formatBytes(current.total)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        Button(
            onClick = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                val base = selected.firstOrNull()?.name?.substringBeforeLast('.') ?: "archive"
                val extension = if (protected) "mgz" else "zip"
                createArchive.launch("$base-$stamp.$extension")
            },
            enabled = !running && selected.isNotEmpty() && passwordProblem == null,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Icon(if (protected) Icons.Filled.Lock else Icons.Filled.Archive, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (protected) "إنشاء أرشيف محمي" else "إنشاء أرشيف ZIP")
        }
        if (selected.isNotEmpty() && passwordProblem != null) {
            Text(
                text = passwordProblem,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        failure?.let { message ->
            ResultCard(
                title = "فشل الإنشاء",
                icon = Icons.Filled.ErrorOutline,
                tint = MaterialTheme.colorScheme.error,
            ) {
                Text(message, style = MaterialTheme.typography.bodySmall)
            }
        }

        outcome?.let { done ->
            val saved = if (done.result.inputBytes > 0) {
                100 - (done.result.outputBytes * 100 / done.result.inputBytes)
            } else {
                0L
            }
            ResultCard("تم بنجاح", Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary) {
                Text(done.name, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "${done.result.entryCount} ملف • ${formatBytes(done.result.inputBytes)} ← ${formatBytes(done.result.outputBytes)}" +
                        " (${if (saved >= 0) "توفير $saved%" else "زيادة ${-saved}%"})",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (done.result.encrypted) "مشفّر بكلمة سر • MGZ1" else "ZIP قياسي",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "بصمة SHA-256: ${done.result.sha256.take(32)}…",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                val context = LocalContext.current
                OutlinedButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = if (done.result.encrypted) "application/octet-stream" else "application/zip"
                        putExtra(Intent.EXTRA_STREAM, done.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(share, "مشاركة الأرشيف"))
                }) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("مشاركة")
                }
            }
        }

        Text(
            text = "الإصدار ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun ExtractScreen(snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var archive by remember { mutableStateOf<SelectedFile?>(null) }
    var probe by remember { mutableStateOf<ArchiveProbe?>(null) }
    var password by rememberSaveable { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<WorkProgress?>(null) }
    var outcome by remember { mutableStateOf<ExtractOutcome?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    val pickArchive = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            val file = SafSupport.describe(context, uri)
            archive = file
            probe = null
            outcome = null
            failure = null
            scope.launch {
                probe = withContext(Dispatchers.IO) { SafSupport.probe(context, uri) }
            }
        }
    }

    val pickFolder = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        val file = archive
        if (treeUri == null || file == null) return@rememberLauncherForActivityResult
        val secret = if (probe?.encrypted == true) password.toCharArray() else null
        running = true
        outcome = null
        failure = null
        progress = WorkProgress(0L, file.size)
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val treeSink = TreeSink(context, treeUri)
                    SafSupport.openDocument(context, file.uri).use { input ->
                        MgzUnpacker.unpack(
                            input = input,
                            password = secret,
                            tempDir = context.cacheDir,
                            sink = { name, size -> treeSink.open(name, size) },
                            onProgress = { done, total -> progress = WorkProgress(done, total) },
                        )
                    }
                }
            }
            running = false
            progress = null
            result.fold(
                onSuccess = { extracted ->
                    outcome = ExtractOutcome(extracted.entries, extracted.bytesOut, extracted.encrypted)
                },
                onFailure = { error ->
                    failure = error.message ?: error.javaClass.simpleName
                    snackbar.showSnackbar("تعذّر فك الضغط")
                },
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle("١. الأرشيف", Icons.Filled.FolderZip)
                Spacer(Modifier.height(8.dp))
                val file = archive
                if (file == null) {
                    Text("اختر ملف .mgz أو .zip لفك ضغطه.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(formatBytes(maxOf(0L, file.size)))
                            val info = probe
                            when {
                                info == null -> append(" • جارٍ الفحص…")
                                info.kind == ArchiveProbe.Kind.MGZ ->
                                    append(" • MGZ1 مشفّر (${info.iterations} دورة)")
                                info.kind == ArchiveProbe.Kind.ZIP -> append(" • ZIP غير مشفّر")
                                else -> append(" • صيغة غير معروفة")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { pickArchive.launch(arrayOf("*/*")) }, enabled = !running) {
                    Text("اختيار أرشيف")
                }
            }
        }

        if (probe?.encrypted == true) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    SectionTitle("٢. كلمة السر", Icons.Filled.Lock)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("كلمة سر الأرشيف") },
                        singleLine = true,
                        enabled = !running,
                        visualTransformation = if (revealed) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { revealed = !revealed }) {
                                Icon(
                                    if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (archive != null && probe?.kind == ArchiveProbe.Kind.UNKNOWN) {
            Text(
                "هذا الملف ليس أرشيفاً يدعمه التطبيق.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (running) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("جارٍ فك الضغط…", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    val current = progress
                    if (current?.fraction != null) {
                        LinearProgressIndicator(
                            progress = { current.fraction ?: 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        Button(
            onClick = { pickFolder.launch(null) },
            enabled = !running && archive != null && probe != null &&
                probe?.kind != ArchiveProbe.Kind.UNKNOWN &&
                (probe?.encrypted != true || password.isNotEmpty()),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Icon(Icons.Filled.FolderZip, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("استخراج إلى مجلد")
        }

        failure?.let { message ->
            ResultCard("فشل الاستخراج", Icons.Filled.ErrorOutline, MaterialTheme.colorScheme.error) {
                Text(message, style = MaterialTheme.typography.bodySmall)
                if (message.contains("password", ignoreCase = true)) {
                    Text("تأكد من كلمة السر ثم أعد المحاولة.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        outcome?.let { done ->
            ResultCard("تم الاستخراج", Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary) {
                Text("${done.entries} ملف • ${formatBytes(done.bytes)}", fontWeight = FontWeight.SemiBold)
                if (done.encrypted) {
                    Text(
                        "تم التحقق من بصمة HMAC-SHA256 بنجاح.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ResultCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint)
                Spacer(Modifier.width(8.dp))
                Text(title, fontWeight = FontWeight.SemiBold, color = tint)
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun PasswordStrength(password: String) {
    if (password.isEmpty()) return
    val score = scoreOf(password)
    val (label, color) = when {
        score <= 1 -> "ضعيفة" to Color(0xFFB3261E)
        score == 2 -> "متوسطة" to Color(0xFFB26A00)
        score == 3 -> "جيدة" to Color(0xFF3F7A1E)
        else -> "قوية" to Color(0xFF0F6B4F)
    }
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(3.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((score + 1) / 5f)
                    .height(6.dp)
                    .background(color, RoundedCornerShape(3.dp)),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text("قوة كلمة السر: $label", style = MaterialTheme.typography.bodySmall)
    }
}

private fun scoreOf(password: String): Int {
    var score = 0
    if (password.length >= 8) score++
    if (password.length >= 14) score++
    if (password.any { it.isDigit() } && password.any { it.isLetter() }) score++
    if (password.any { !it.isLetterOrDigit() }) score++
    return score.coerceIn(0, 4)
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "؟"
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}
