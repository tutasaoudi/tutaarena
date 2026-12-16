package com.mathmaster.app.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mathmaster.app.data.DatabaseProvider
import com.mathmaster.app.data.ProblemEntity
import com.mathmaster.app.util.LatexPretty
import com.mathmaster.engine.SolveResult
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("mathmaster", Context.MODE_PRIVATE)
    private val dao = DatabaseProvider.get(application).problemDao()

    var language by mutableStateOf(prefs.getString("lang", "ar") ?: "ar")
        private set

    var darkMode by mutableStateOf(prefs.getBoolean("dark", false))
        private set

    val problems: StateFlow<List<ProblemEntity>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun applyLanguage(code: String) {
        language = code
        prefs.edit().putString("lang", code).apply()
    }

    fun applyDarkMode(value: Boolean) {
        darkMode = value
        prefs.edit().putBoolean("dark", value).apply()
    }

    fun save(section: String, input: String, result: SolveResult) {
        if (result.summary.isBlank() && result.steps.isEmpty()) return
        val stepsText = buildString {
            appendLine(result.summary)
            result.steps.forEach { step ->
                appendLine()
                appendLine("• ${step.title}")
                if (step.latex.isNotBlank()) appendLine("   " + LatexPretty.pretty(step.latex))
                if (step.note.isNotBlank()) appendLine("   " + step.note)
            }
        }
        viewModelScope.launch {
            dao.insert(
                ProblemEntity(
                    section = section,
                    input = input,
                    summary = result.summary,
                    latex = result.latex,
                    stepsText = stepsText,
                    exact = result.exact
                )
            )
        }
    }

    fun toggleFavorite(problem: ProblemEntity) {
        viewModelScope.launch { dao.setFavorite(problem.id, !problem.favorite) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { dao.delete(id) }
    }

    fun clearAll() {
        viewModelScope.launch { dao.clear() }
    }
}
