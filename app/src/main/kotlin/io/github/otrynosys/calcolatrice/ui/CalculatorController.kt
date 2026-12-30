package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.expression.ExactEvaluator
import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

data class CalculatorUiState(
    val expression: String = "",
    val result: String = "",
    val errorMessage: String? = null,
    val isCalculating: Boolean = false,
)

/**
 * Controller dell'interfaccia calcolatrice.
 *
 * Delega interamente parsing e valutazione a [ExactEvaluator] su un [workerExecutor]
 * separato dal thread dell'interfaccia, con annullamento cooperativo delle richieste superate.
 */
class CalculatorController(
    private val budget: ComputationBudget = ComputationBudget(),
    private val workerExecutor: Executor,
    private val uiExecutor: Executor,
    private val onStateChanged: (CalculatorUiState) -> Unit,
) {
    private val requestCounter = AtomicLong(0L)

    @Volatile
    private var activeToken: CancellationToken? = null

    @Volatile
    var state: CalculatorUiState = CalculatorUiState()
        private set

    fun append(snippet: String) {
        cancelRunning()
        updateState(
            state.copy(
                expression = state.expression + snippet,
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
                errorMessage = null,
                isCalculating = false,
            ),
        )
    }

    fun clear() {
        cancelRunning()
        updateState(CalculatorUiState())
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
                        val formatted = formatExactResult(outcome.value.toString())
                        if (formatted != null) {
                            updateState(
                                state.copy(
                                    result = formatted,
                                    errorMessage = null,
                                    isCalculating = false,
                                ),
                            )
                        } else {
                            updateState(
                                state.copy(
                                    result = "",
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

    fun cancelRunning() {
        requestCounter.incrementAndGet()
        activeToken?.cancel()
        activeToken = null
    }

    private fun updateState(newState: CalculatorUiState) {
        state = newState
        onStateChanged(newState)
    }

    private fun formatExactResult(raw: String): String? =
        if (raw.length > MAX_DISPLAY_CHARS) null else "= $raw"

    private companion object {
        const val MAX_DISPLAY_CHARS = 10_000
    }
}
