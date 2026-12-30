package io.github.otrynosys.calcolatrice.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import io.github.otrynosys.calcolatrice.number.NumericValue
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * ViewModel della calcolatrice: sopravvive alle rotazioni/cambi configurazione in memoria
 * e persiste lo stato di sessione in [SavedStateHandle] (oltre alla preferenza DEC/FRAZ
 * in [DisplayModeStorage]).
 */
class CalculatorViewModel(
    private val savedStateHandle: SavedStateHandle,
    displayModeStorage: DisplayModeStorage,
    clipboardGateway: ClipboardGateway = InMemoryClipboardGateway(),
    workerExecutor: Executor? = null,
    uiExecutor: Executor? = null,
) : ViewModel() {

    private val ownedWorker: ExecutorService? = if (workerExecutor == null) {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "calcolatrice-worker").apply { isDaemon = true }
        }
    } else {
        null
    }

    private val effectiveWorker: Executor = workerExecutor ?: ownedWorker!!
    private val effectiveUi: Executor = uiExecutor ?: run {
        val handler = Handler(Looper.getMainLooper())
        Executor { task -> handler.post(task) }
    }

    private val initialState: CalculatorUiState = restoreFromHandle(savedStateHandle, displayModeStorage)

    private val _uiState = mutableStateOf(initialState)
    val uiState: State<CalculatorUiState> = _uiState

    private val controller = CalculatorController(
        workerExecutor = effectiveWorker,
        uiExecutor = effectiveUi,
        displayModeStorage = displayModeStorage,
        clipboardGateway = clipboardGateway,
        initialState = initialState,
        onStateChanged = { newState ->
            _uiState.value = newState
            saveToHandle(savedStateHandle, CalculatorSessionSnapshot.fromUiState(newState))
        },
    )

    fun append(snippet: String) = controller.append(snippet)

    fun replaceExpression(newExpression: String) = controller.replaceExpression(newExpression)

    fun pasteFromClipboard() = controller.pasteFromClipboard()

    fun copyExpression() = controller.copyExpression()

    fun copyResult() = controller.copyResult()

    fun copyProcedure() = controller.copyProcedure()

    fun backspace() = controller.backspace()

    fun clear() = controller.clear()

    fun evaluate() = controller.evaluate()

    fun toggleDisplayMode() = controller.toggleDisplayMode()

    fun togglePrecisionMode() = controller.togglePrecisionMode()

    fun cyclePrecisionPreset() = controller.cyclePrecisionPreset()

    fun toggleAngleUnit() = controller.toggleAngleUnit()

    fun insertAns() = controller.insertAns()

    fun memoryClear() = controller.memoryClear()

    fun memoryRecall() = controller.memoryRecall()

    fun memoryAdd() = controller.memoryAdd()

    fun memorySubtract() = controller.memorySubtract()

    fun restoreFromHistory(entry: CalculationHistoryEntry) = controller.restoreFromHistory(entry)

    fun clearHistory() = controller.clearHistory()

    fun toggleProcedurePanel() = controller.toggleProcedurePanel()

    fun closeProcedurePanel() = controller.closeProcedurePanel()

    fun setTraceLevel(level: io.github.otrynosys.calcolatrice.kernel.TraceLevel) = controller.setTraceLevel(level)

    fun setMemory(value: NumericValue?) = controller.setMemory(value)

    override fun onCleared() {
        controller.cancelRunning()
        ownedWorker?.shutdownNow()
        super.onCleared()
    }

    companion object {
        private const val KEY_HAS_STATE = "has_state"
        private const val KEY_EXPRESSION = "expression"
        private const val KEY_LAST_RES_NUM = "last_res_num"
        private const val KEY_LAST_RES_DEN = "last_res_den"
        private const val KEY_IS_EDITING = "is_editing"
        private const val KEY_ANS_NUM = "ans_num"
        private const val KEY_ANS_DEN = "ans_den"
        private const val KEY_MEM_NUM = "mem_num"
        private const val KEY_MEM_DEN = "mem_den"
        private const val KEY_DISPLAY_MODE = "display_mode"
        private const val KEY_SHOW_FULL_PRECISION = "show_full_precision"
        private const val KEY_PRECISION_DIGITS = "precision_digits"
        private const val KEY_ANGLE_UNIT = "angle_unit"
        private const val KEY_HISTORY_EXPRS = "history_exprs"
        private const val KEY_HISTORY_RESULTS = "history_results"
        private const val KEY_TRACE_LEVEL = "trace_level"
        private const val KEY_ERROR_MSG = "error_msg"

        fun factory(
            displayModeStorage: DisplayModeStorage,
            clipboardGateway: ClipboardGateway,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(
                    modelClass: Class<T>,
                    extras: CreationExtras,
                ): T {
                    val handle = extras.createSavedStateHandle()
                    return CalculatorViewModel(handle, displayModeStorage, clipboardGateway) as T
                }
            }

        private fun restoreFromHandle(
            handle: SavedStateHandle,
            displayModeStorage: DisplayModeStorage,
        ): CalculatorUiState {
            if (handle.get<Boolean>(KEY_HAS_STATE) != true) {
                val loadedPrecision = displayModeStorage.loadPrecisionDigits()
                return CalculatorUiState(
                    displayMode = displayModeStorage.load(),
                    angleUnit = displayModeStorage.loadAngleUnit(),
                    showFullPrecision = loadedPrecision > io.github.otrynosys.calcolatrice.number.ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS,
                    precisionDigits = loadedPrecision,
                )
            }
            val snapshot = CalculatorSessionSnapshot(
                expression = handle.get<String>(KEY_EXPRESSION) ?: "",
                lastResultNum = handle.get<String>(KEY_LAST_RES_NUM),
                lastResultDen = handle.get<String>(KEY_LAST_RES_DEN),
                isEditing = handle.get<Boolean>(KEY_IS_EDITING) ?: true,
                ansNum = handle.get<String>(KEY_ANS_NUM),
                ansDen = handle.get<String>(KEY_ANS_DEN),
                memoryNum = handle.get<String>(KEY_MEM_NUM),
                memoryDen = handle.get<String>(KEY_MEM_DEN),
                displayMode = handle.get<String>(KEY_DISPLAY_MODE) ?: displayModeStorage.load().name,
                showFullPrecision = handle.get<Boolean>(KEY_SHOW_FULL_PRECISION) ?: false,
                angleUnit = handle.get<String>(KEY_ANGLE_UNIT) ?: displayModeStorage.loadAngleUnit().name,
                historyExpressions = handle.get<ArrayList<String>>(KEY_HISTORY_EXPRS) ?: emptyList(),
                historyResults = handle.get<ArrayList<String>>(KEY_HISTORY_RESULTS) ?: emptyList(),
                traceLevel = handle.get<String>(KEY_TRACE_LEVEL) ?: io.github.otrynosys.calcolatrice.kernel.TraceLevel.ESSENTIAL.name,
                errorMessage = handle.get<String>(KEY_ERROR_MSG),
                precisionDigits = handle.get<Int>(KEY_PRECISION_DIGITS),
            )
            return snapshot.toUiState()
        }

        private const val MAX_BINDER_FIELD_CHARS = 20_000

        private fun saveToHandle(handle: SavedStateHandle, snapshot: CalculatorSessionSnapshot) {
            handle[KEY_HAS_STATE] = true
            handle[KEY_EXPRESSION] = snapshot.expression
            // Evita TransactionTooLargeException su Android Binder (~1 MB) per risultati 50k–100k cifre;
            // il ViewModel mantiene comunque il valore integrale in memoria durante le rotazioni.
            val saveLast = (snapshot.lastResultNum?.length ?: 0) <= MAX_BINDER_FIELD_CHARS
            val saveAns = (snapshot.ansNum?.length ?: 0) <= MAX_BINDER_FIELD_CHARS
            val saveMem = (snapshot.memoryNum?.length ?: 0) <= MAX_BINDER_FIELD_CHARS
            handle[KEY_LAST_RES_NUM] = if (saveLast) snapshot.lastResultNum else null
            handle[KEY_LAST_RES_DEN] = if (saveLast) snapshot.lastResultDen else null
            handle[KEY_IS_EDITING] = snapshot.isEditing
            handle[KEY_ANS_NUM] = if (saveAns) snapshot.ansNum else null
            handle[KEY_ANS_DEN] = if (saveAns) snapshot.ansDen else null
            handle[KEY_MEM_NUM] = if (saveMem) snapshot.memoryNum else null
            handle[KEY_MEM_DEN] = if (saveMem) snapshot.memoryDen else null
            handle[KEY_DISPLAY_MODE] = snapshot.displayMode
            handle[KEY_SHOW_FULL_PRECISION] = snapshot.showFullPrecision
            handle[KEY_PRECISION_DIGITS] = snapshot.precisionDigits
            handle[KEY_ANGLE_UNIT] = snapshot.angleUnit
            val safeHistory = snapshot.historyExpressions.zip(snapshot.historyResults)
                .filter { (_, r) -> r.length <= MAX_BINDER_FIELD_CHARS }
            handle[KEY_HISTORY_EXPRS] = ArrayList(safeHistory.map { it.first })
            handle[KEY_HISTORY_RESULTS] = ArrayList(safeHistory.map { it.second })
            handle[KEY_TRACE_LEVEL] = snapshot.traceLevel
            handle[KEY_ERROR_MSG] = snapshot.errorMessage
        }
    }
}
