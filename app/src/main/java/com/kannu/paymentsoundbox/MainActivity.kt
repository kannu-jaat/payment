package com.kannu.paymentsoundbox

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.kannu.paymentsoundbox.ui.MainScreen
import com.kannu.paymentsoundbox.ui.SoundboxViewModel
import com.kannu.paymentsoundbox.ui.theme.KannuSoundboxTheme

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: SoundboxViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Crisp dark icons on clean light status/navigation bars
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE,
            ),
        )

        val app = application as KannuSoundboxApp
        viewModel = ViewModelProvider(
            this,
            SoundboxViewModel.Factory(app, app.container),
        )[SoundboxViewModel::class.java]

        setContent {
            KannuSoundboxTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemState()
    }
}
