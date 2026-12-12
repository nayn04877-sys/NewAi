package com.forgelab.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.forgelab.ai.ui.ForgeLabRoot
import com.forgelab.ai.ui.theme.ForgeLabTheme
import com.forgelab.ai.ui.theme.Midnight

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as ForgeLabApp).graph
        setContent {
            ForgeLabTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Midnight) {
                    val sessionVm: com.forgelab.ai.ui.screens.AuthViewModel = viewModel(
                        factory = viewModelFactory { initializer { com.forgelab.ai.ui.screens.AuthViewModel(graph) } }
                    )
                    val state by sessionVm.state.collectAsState()
                    ForgeLabRoot(graph = graph, authVm = sessionVm, authState = state)
                }
            }
        }
    }
}
