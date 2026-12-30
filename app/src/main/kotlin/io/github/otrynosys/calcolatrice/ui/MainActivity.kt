package io.github.otrynosys.calcolatrice.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val storage = SharedPreferencesDisplayModeStorage(applicationContext)
        val viewModel = ViewModelProvider(
            this,
            CalculatorViewModel.factory(storage),
        )[CalculatorViewModel::class.java]

        setContent {
            MaterialTheme {
                CalculatorScreen(
                    state = viewModel.uiState.value,
                    onAppend = viewModel::append,
                    onBackspace = viewModel::backspace,
                    onClear = viewModel::clear,
                    onEvaluate = viewModel::evaluate,
                    onToggleDisplayMode = viewModel::toggleDisplayMode,
                )
            }
        }
    }
}
