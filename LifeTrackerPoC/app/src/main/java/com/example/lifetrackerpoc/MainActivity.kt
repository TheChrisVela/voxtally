package com.example.lifetrackerpoc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.lifetrackerpoc.poc.GameViewModel
import com.example.lifetrackerpoc.poc.LifeTrackerScreen
import com.example.lifetrackerpoc.theme.LifeTrackerPoCTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    setContent {
      LifeTrackerPoCTheme { 
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { 
            val viewModel: GameViewModel = viewModel()
            LifeTrackerScreen(viewModel = viewModel)
        } 
      }
    }
  }
}
