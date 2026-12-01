package com.smfta.aipro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.smfta.aipro.ui.SmftaMainApp
import com.smfta.aipro.ui.theme.SmftaAiProTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmftaAiProTheme {
                SmftaMainApp()
            }
        }
    }
}
