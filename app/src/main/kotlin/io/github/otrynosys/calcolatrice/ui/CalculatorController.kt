package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.expression.ExactEvaluator
import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import java.math.BigInteger
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

data class CalculatorUiState(
    val expression: String = "",
    val result: String = "",
    val lastExactResult: ExactNumber? = null,
    val isEditing: Boolean = true,
    val ans: ExactNumber? = null,
    val memory: ExactNumber? = null,
    val displayMode: DisplayMode = DisplayMode.DEC,
    val errorMessage: String? = null,
    val isCalculating: Boolean = false,
)

/**
 * Snapshot serializzabile dello stato della calcolatrice (per `SavedStateHandle` su rotazione
 * e process death), composto esclusivamente da tipi primitivi/String.
 */
data class CalculatorSessionSnapshot(
    val expression: String = "",
    val lastResultNum: String? = null,
    val lastResultDen: String? = null,
    val isEditing: Boolean = true,
    val ansNum: String? = null,
    val ansDen: String? = null,
    val memoryNum: String? = null,
    val memoryDen: String? = null,
    val displayMode: String = DisplayMode.DEC.name,
    val errorMessage: String? = null,
) {
    fun toUiState(): CalculatorUiState {
        val mode = if (displayMode == DisplayMode.FRAZ.name) DisplayMode.FRAZ else DisplayMode.DEC
        val lastExact = decodeExact(lastResultNum, lastResultDen)
        val formattedResult = if (lastExact != null) {
            ExactResultFormatter.format(lastExact, mode) ?: ""
        } else {
            ""
        }
        return CalculatorUiState(
            expression = normalizeDisplayExpression(expression),
            result = formattedResult,
            lastExactResult = lastExact,
            isEditing = isEditing,
            ans = decodeExact(ansNum, ansDen),
            memory = decodeExact(memoryNum, memoryDen),
            displayMode = mode,
            errorMessage = errorMessage,
            isCalculating = false,
        )
    }

    companion object {
        fun fromUiState(state: CalculatorUiState): CalculatorSessionSnapshot =
            CalculatorSessionSnapshot(
                expression = state.expression,
                lastResultNum = state.lastExactResult?.numerator?.toString(),
                lastResultDen = state.lastExactResult?.denominator?.toString(),
                isEditing = state.isEditing,
                ansNum = state.ans?.numerator?.toString(),
                ansDen = state.ans?.denominator?.toString(),
                memoryNum = state.memory?.numerator?.toString(),
                memoryDen = state.memory?.denominator?.toString(),
                displayMode = state.displayMode.name,
                errorMessage = state.errorMessage,
            )

        private fun decodeExact(num: String?, den: String?): ExactNumber? {
            if (num == null || den == null) return null
            return try {
                ExactNumber.of(BigInteger(num), BigInteger(den))
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

internal fun normalizeDisplayExpression(expression: String): String =
    expression.replace('*', '×')

/**
 * Controller dell'interfaccia calcolatrice.
 *
 * Delega interamente parsing e valutazione a [ExactEvaluator] su un [workerExecutor]
 * separato dal thread dell'interfaccia, con annullamento cooperativo delle richieste superate.
 * Mantiene il valore interno esatto ([CalculatorUiState.lastExactResult], [CalculatorUiState.ans],
 * [CalculatorUiState.memory]) e separa la formattazione DEC/FRAZ dal calcolo.
 */
class CalculatorController(
    private val budget: ComputationBudget = ComputationBudget(),
    private val workerExecutor: Executor,
    private val uiExecutor: Executor,
    private val displayModeStorage: DisplayModeStorage = InMemoryDisplayModeStorage(),
    initialState: CalculatorUiState? = null,
    private val onStateChanged: (CalculatorUiState) -> Unit,
) {
    private val requestCounter = AtomicLong(0L)

    @Volatile
    private var activeToken: CancellationToken? = null

    @Volatile
    var state: CalculatorUiState = initialState ?: CalculatorUiState(
        displayMode = displayModeStorage.load(),
    )
        private set

    fun append(snippet: String) {
        cancelRunning()
        val normalized = normalizeDisplayExpression(snippet)
        updateState(
            state.copy(
                expression = state.expression + normalized,
                isEditing = true,
                errorMessage = null,
                isCalculating = false,
            ),
        )
    }

    fun backspace() {
        cancelRunning()
        val current = state.expression
        val next = when {
            current.isEmpty() -> ""
            current.endsWith(" mod ") -> current.dropLast(5)
            current.endsWith("abs(") -> current.dropLast(4)
            else -> current.dropLast(1)
        }
        updateState(
            state.copy(
                expression = next,
                isEditing = true,
                errorMessage = null,
                isCalculating = false,
            ),
        )
    }

    fun clear() {
        cancelRunning()
        updateState(
            state.copy(
                expression = "",
                result = "",
                lastExactResult = null,
                isEditing = true,
                errorMessage = null,
                isCalculating = false,
            ),
        )
    }

    /** Alterna la modalità di visualizzazione DEC ↔ FRAZ senza alterare i valori esatti interni. */
    fun toggleDisplayMode() {
        val nextMode = when (state.displayMode) {
            DisplayMode.DEC -> DisplayMode.FRAZ
            DisplayMode.FRAZ -> DisplayMode.DEC
        }
        setDisplayMode(nextMode)
    }

    fun setDisplayMode(mode: DisplayMode) {
        displayModeStorage.save(mode)
        val exact = state.lastExactResult
        if (exact == null) {
            updateState(state.copy(displayMode = mode))
            return
        }
        val formatted = ExactResultFormatter.format(exact, mode)
        if (formatted != null) {
            updateState(
                state.copy(
                    displayMode = mode,
                    result = formatted,
                    errorMessage = null,
                ),
            )
        } else {
            updateState(
                state.copy(
                    displayMode = mode,
                    result = "",
                    errorMessage = "Risultato troppo lungo da visualizzare.",
                ),
            )
        }
    }

    /** Aggiorna la memoria esatta M (preservata su rotazione e cambio DEC/FRAZ). */
    fun setMemory(value: ExactNumber?) {
        updateState(state.copy(memory = value))
    }

    fun evaluate() {
        val expr = state.expression
        cancelRunning()

        val requestId = requestCounter.incrementAndGet()
        val token = CancellationToken()
        activeToken = token

        updateState(
            state.copy(
                errorMessage = null,
                isCalculating = true,
            ),
        )

        workerExecutor.execute {
            val context = ExecutionContext(budget = budget, cancellation = token)
            val outcome = ExactEvaluator.evaluate(expr, context)

            uiExecutor.execute {
                if (requestCounter.get() != requestId) return@execute
                when (outcome) {
                    is MathResult.Success -> {
                        val exactValue = outcome.value
                        val formatted = ExactResultFormatter.format(exactValue, state.displayMode)
                        if (formatted != null) {
                            updateState(
                                state.copy(
                                    result = formatted,
                                    lastExactResult = exactValue,
                                    isEditing = false,
                                    ans = exactValue,
                                    errorMessage = null,
                                    isCalculating = false,
                                ),
                            )
                        } else {
                            updateState(
                                state.copy(
                                    result = "",
                                    lastExactResult = exactValue,
                                    isEditing = false,
                                    ans = exactValue,
                                    errorMessage = "Risultato troppo lungo da visualizzare.",
                                    isCalculating = false,
                                ),
                            )
                        }
                    }

                    is MathResult.Failure -> {
                        if (outcome.error is MathError.Cancelled) {
                            updateState(state.copy(isCalculating = false))
                        } else {
                            updateState(
                                state.copy(
                                    result = "",
                                    lastExactResult = null,
                                    errorMessage = ErrorFormatter.format(outcome.error),
                                    isCalculating = false,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun snapshot(): CalculatorSessionSnapshot = CalculatorSessionSnapshot.fromUiState(state)

    fun cancelRunning() {
        requestCounter.incrementAndGet()
        activeToken?.cancel()
        activeToken = null
    }

    private fun updateState(newState: CalculatorUiState) {
        state = newState
        onStateChanged(newState)
    }
}
