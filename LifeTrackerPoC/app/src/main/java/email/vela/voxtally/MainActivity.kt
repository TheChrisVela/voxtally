package email.vela.voxtally

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import email.vela.voxtally.poc.GameViewModel
import email.vela.voxtally.poc.LifeTrackerScreen
import email.vela.voxtally.theme.LifeTrackerPoCTheme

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
