package io.github.otrynosys.calcolatrice.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private val workerExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "calcolatrice-worker").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val uiState = mutableStateOf(CalculatorUiState())

    private lateinit var controller: CalculatorController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        controller = CalculatorController(
            workerExecutor = workerExecutor,
            uiExecutor = { task -> mainHandler.post(task) },
            onStateChanged = { newState -> uiState.value = newState },
        )

        setContent {
            MaterialTheme {
                CalculatorScreen(
                    state = uiState.value,
                    onAppend = controller::append,
                    onBackspace = controller::backspace,
                    onClear = controller::clear,
                    onEvaluate = controller::evaluate,
                )
            }
        }
    }

    override fun onDestroy() {
        controller.cancelRunning()
        workerExecutor.shutdownNow()
        super.onDestroy()
    }
}
