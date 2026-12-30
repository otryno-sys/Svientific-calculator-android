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
        val clipboard = AndroidClipboardGateway(applicationContext)
        val viewModel = ViewModelProvider(
            this,
            CalculatorViewModel.factory(storage, clipboard),
        )[CalculatorViewModel::class.java]

        setContent {
            MaterialTheme {
                CalculatorScreen(
                    state = viewModel.uiState.value,
                    onAppend = viewModel::append,
                    onReplaceExpression = viewModel::replaceExpression,
                    onPaste = viewModel::pasteFromClipboard,
                    onCopyExpression = viewModel::copyExpression,
                    onCopyResult = viewModel::copyResult,
                    onBackspace = viewModel::backspace,
                    onClear = viewModel::clear,
                    onEvaluate = viewModel::evaluate,
                    onToggleDisplayMode = viewModel::toggleDisplayMode,
                    onTogglePrecisionMode = viewModel::cyclePrecisionPreset,
                    onToggleAngleUnit = viewModel::toggleAngleUnit,
                    onInsertAns = viewModel::insertAns,
                    onMemoryClear = viewModel::memoryClear,
                    onMemoryRecall = viewModel::memoryRecall,
                    onMemoryAdd = viewModel::memoryAdd,
                    onMemorySubtract = viewModel::memorySubtract,
                    onRestoreHistory = viewModel::restoreFromHistory,
                    onClearHistory = viewModel::clearHistory,
                    onToggleProcedurePanel = viewModel::toggleProcedurePanel,
                    onCloseProcedurePanel = viewModel::closeProcedurePanel,
                    onSelectTraceLevel = viewModel::setTraceLevel,
                    onCopyProcedure = viewModel::copyProcedure,
                )
            }
        }
    }
}
