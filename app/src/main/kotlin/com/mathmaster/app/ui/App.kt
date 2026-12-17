package com.mathmaster.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mathmaster.app.ui.screens.AboutScreen
import com.mathmaster.app.ui.screens.Credits
import com.mathmaster.app.ui.screens.NumbersScreen
import com.mathmaster.app.ui.screens.ChronosScreen
import com.mathmaster.app.ui.screens.TrainingScreen
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.mathmaster.app.i18n.LANGUAGES
import com.mathmaster.app.i18n.LocalLang
import com.mathmaster.app.i18n.tr
import com.mathmaster.app.ui.screens.CalculatorScreen
import com.mathmaster.app.ui.screens.CalculusScreen
import com.mathmaster.app.ui.screens.ComplexScreen
import com.mathmaster.app.ui.screens.ConicsScreen
import com.mathmaster.app.ui.screens.EquationScreen
import com.mathmaster.app.ui.screens.GeometryScreen
import com.mathmaster.app.ui.screens.Graph3DScreen
import com.mathmaster.app.ui.screens.GraphingScreen
import com.mathmaster.app.ui.screens.HistoryScreen
import com.mathmaster.app.ui.screens.LinearAlgebraScreen
import com.mathmaster.app.ui.screens.OdeScreen
import com.mathmaster.app.ui.screens.SequencesScreen
import com.mathmaster.app.ui.screens.StatisticsScreen
import com.mathmaster.app.ui.screens.SystemsScreen
import com.mathmaster.app.ui.screens.TransformsScreen
import com.mathmaster.app.ui.theme.MathMasterTheme

object Routes {
    const val HOME = "home"
    const val EQUATIONS = "equations"
    const val CALCULATOR = "calculator"
    const val GRAPHING = "graphing"
    const val CONICS = "conics"
    const val CALCULUS = "calculus"
    const val LINALG = "linalg"
    const val GEOMETRY = "geometry"
    const val SEQUENCES = "sequences"
    const val COMPLEX = "complex"
    const val ODE = "ode"
    const val STATISTICS = "statistics"
    const val TRANSFORMS = "transforms"
    const val SYSTEMS = "systems"
    const val HISTORY = "history"
    const val GRAPH3D = "graph3d"
    const val NUMBERS = "numbers"
    const val CHRONOS = "chronos"
    const val TRAINING = "training"
    const val ABOUT = "about"
}

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val lang = vm.language
    val dark = vm.darkMode
    val direction = if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLang provides lang, LocalLayoutDirection provides direction) {
        MathMasterTheme(dark = dark) {
            val nav = rememberNavController()
            val back: () -> Unit = { nav.popBackStack() }
            NavHost(navController = nav, startDestination = Routes.HOME) {
                composable(Routes.HOME) {
                    HomeScreen(
                        vm = vm,
                        onOpen = { route -> nav.navigate(route) }
                    )
                }
                composable(Routes.EQUATIONS) { EquationScreen(vm, back) }
                composable(Routes.SYSTEMS) { SystemsScreen(vm, back) }
                composable(Routes.CALCULATOR) { CalculatorScreen(back) }
                composable(Routes.GRAPHING) { GraphingScreen(vm, back) }
                composable(Routes.GRAPH3D) { Graph3DScreen(vm, back) }
                composable(Routes.CONICS) { ConicsScreen(vm, back) }
                composable(Routes.CALCULUS) { CalculusScreen(vm, back) }
                composable(Routes.LINALG) { LinearAlgebraScreen(vm, back) }
                composable(Routes.GEOMETRY) { GeometryScreen(vm, back) }
                composable(Routes.SEQUENCES) { SequencesScreen(vm, back) }
                composable(Routes.COMPLEX) { ComplexScreen(vm, back) }
                composable(Routes.ODE) { OdeScreen(vm, back) }
                composable(Routes.STATISTICS) { StatisticsScreen(vm, back) }
                composable(Routes.TRANSFORMS) { TransformsScreen(vm, back) }
                composable(Routes.NUMBERS) { NumbersScreen(vm, back) }
                composable(Routes.CHRONOS) { ChronosScreen(back) }
                composable(Routes.TRAINING) { TrainingScreen(back) }
                composable(Routes.ABOUT) { AboutScreen(back) }
                composable(Routes.HISTORY) { HistoryScreen(vm, back) }
            }
        }
    }
}

private data class Section(
    val route: String,
    val titleKey: String,
    val icon: ImageVector,
    val tint: Color
)

private val SECTIONS = listOf(
    Section(Routes.EQUATIONS, "sec_equations", Icons.Filled.Functions, Color(0xFF2D5BD1)),
    Section(Routes.CALCULATOR, "sec_calculator", Icons.Filled.Calculate, Color(0xFF0E9384)),
    Section(Routes.GRAPHING, "sec_graphing", Icons.Filled.ShowChart, Color(0xFF7C5CD6)),
    Section(Routes.GRAPH3D, "sec_graph3d", Icons.Filled.GridOn, Color(0xFF2B8CD9)),
    Section(Routes.CONICS, "sec_conics", Icons.Filled.Timeline, Color(0xFFD64550)),
    Section(Routes.CALCULUS, "sec_calculus", Icons.Filled.Insights, Color(0xFFB4621B)),
    Section(Routes.LINALG, "sec_linalg", Icons.Filled.GridOn, Color(0xFF2E7D6B)),
    Section(Routes.GEOMETRY, "sec_geometry", Icons.Filled.Straighten, Color(0xFF4A5BB5)),
    Section(Routes.SEQUENCES, "sec_sequences", Icons.Filled.Numbers, Color(0xFF8E44AD)),
    Section(Routes.NUMBERS, "sec_numbers", Icons.Filled.Percent, Color(0xFF146C94)),
    Section(Routes.CHRONOS, "sec_chronos", Icons.Filled.Timeline, Color(0xFF1D3F72)),
    Section(Routes.TRAINING, "sec_training", Icons.Filled.Edit, Color(0xFFB03A8C)),
    Section(Routes.COMPLEX, "sec_complex", Icons.Filled.Science, Color(0xFF1F7A8C)),
    Section(Routes.ODE, "sec_ode", Icons.Filled.Timeline, Color(0xFFC0392B)),
    Section(Routes.STATISTICS, "sec_statistics", Icons.Filled.Percent, Color(0xFF2E9E5B)),
    Section(Routes.TRANSFORMS, "sec_transforms", Icons.Filled.Insights, Color(0xFF6D4C9F)),
    Section(Routes.SYSTEMS, "sec_systems", Icons.Filled.GridOn, Color(0xFF37474F)),
    Section(Routes.HISTORY, "sec_history", Icons.Filled.History, Color(0xFF546E7A)),
    Section(Routes.ABOUT, "sec_about", Icons.Filled.Info, Color(0xFF4E5D6C))
)

@Composable
fun HomeScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    var langMenu by remember { mutableStateOf(false) }
    val lang = vm.language
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("app"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        tr("tagline"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { langMenu = true }) {
                        Icon(Icons.Filled.Translate, contentDescription = tr("language"))
                    }
                    DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                        LANGUAGES.forEach { l ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        l.label + if (l.code == lang) "  ✓" else "",
                                        fontWeight = if (l.code == lang) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    vm.applyLanguage(l.code)
                                    langMenu = false
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = { vm.applyDarkMode(!vm.darkMode) }) {
                    Icon(
                        if (vm.darkMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = tr("theme")
                    )
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(SECTIONS.size) { index ->
                    val section = SECTIONS[index]
                    SectionCard(section = section, onClick = { onOpen(section.route) })
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    tr("engine_note"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("developer") + ": " + tr("developer_name") + " · " + Credits.PHONE,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        tr("sec_about"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onOpen(Routes.ABOUT) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCard(section: Section, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.height(102.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Surface(
                shape = CircleShape,
                color = section.tint.copy(alpha = 0.15f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(section.icon, contentDescription = null, tint = section.tint, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                tr(section.titleKey),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2
            )
        }
    }
}
