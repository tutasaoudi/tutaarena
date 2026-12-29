package com.tuta.mgzguard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.tuta.mgzguard.ui.ArchiveApp
import com.tuta.mgzguard.ui.MgzTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MgzTheme {
                // The interface is Arabic, so the layout direction is fixed to RTL.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ArchiveApp()
                }
            }
        }
    }
}
