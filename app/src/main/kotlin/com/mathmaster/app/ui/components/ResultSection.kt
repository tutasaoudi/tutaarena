package com.mathmaster.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.mathmaster.app.ui.MainViewModel
import com.mathmaster.app.util.Export
import com.mathmaster.app.util.LatexPretty
import com.mathmaster.engine.SolveResult

/** Result card wired to the clipboard, Room history, PDF export and sharing. */
@Composable
fun ResultSection(
    vm: MainViewModel,
    sectionKey: String,
    input: String,
    result: SolveResult?,
    extraContent: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    ResultPanel(
        result = result,
        onCopyLatex = { clipboard.setText(AnnotatedString(it)) },
        onSave = { result?.let { vm.save(sectionKey, input, it) } },
        onExportPdf = {
            result?.let {
                val file = Export.resultPdf(context, it.title, input, it)
                Export.share(context, file, "application/pdf")
            }
        },
        onShare = {
            result?.let { r ->
                val text = buildString {
                    appendLine(r.title)
                    appendLine(input)
                    appendLine(r.summary)
                    if (r.latex.isNotBlank()) appendLine(LatexPretty.pretty(r.latex))
                    r.steps.forEach { step ->
                        appendLine("• ${step.title}")
                        if (step.latex.isNotBlank()) appendLine("   " + LatexPretty.pretty(step.latex))
                    }
                }
                Export.shareText(context, text)
            }
        },
        extraContent = extraContent
    )
}
