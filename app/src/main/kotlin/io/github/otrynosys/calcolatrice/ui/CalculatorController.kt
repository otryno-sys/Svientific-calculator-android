package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.expression.EvaluationEnvironment
import io.github.otrynosys.calcolatrice.expression.ScientificEvaluator
import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import io.github.otrynosys.calcolatrice.number.NumericValue
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

data class CalculatorUiState(
    val expression: String = "",
    val result: String = "",
    val lastResult: NumericValue? = null,
    val isEditing: Boolean = true,
    val ans: NumericValue? = null,
    val memory: NumericValue? = null,
    val displayMode: DisplayMode = DisplayMode.DEC,
    val showFullPrecision: Boolean = false,
    val angleUnit: AngleUnit = AngleUnit.RADIANS,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val isCalculating: Boolean = false,
) {
    /** Comodo accesso al risultato esatto, o `null` se assente o approssimato. */
    val lastExactResult: ExactNumber? get() = lastResult as? ExactNumber
}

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
    val showFullPrecision: Boolean = false,
    val errorMessage: String? = null,
) {
    fun toUiState(): CalculatorUiState {
        val mode = if (displayMode == DisplayMode.FRAZ.name) DisplayMode.FRAZ else DisplayMode.DEC
        val lastValue = decodeNumeric(lastResultNum, lastResultDen)
        val sigDigits = if (showFullPrecision) {
            ExactResultFormatter.EXTENDED_APPROX_SIGNIFICANT_DIGITS
        } else {
            ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
        }
        val formattedResult = if (lastValue != null) {
            ExactResultFormatter.format(lastValue, mode, approxSignificantDigits = sigDigits) ?: ""
        } else {
            ""
        }
        return CalculatorUiState(
            expression = normalizeDisplayExpression(expression),
            result = formattedResult,
            lastResult = lastValue,
            isEditing = isEditing,
            ans = decodeNumeric(ansNum, ansDen),
            memory = decodeNumeric(memoryNum, memoryDen),
            displayMode = mode,
            showFullPrecision = showFullPrecision,
            errorMessage = errorMessage,
            statusMessage = null,
            isCalculating = false,
        )
    }

    companion object {
        private const val APPROX_MARKER = "APPROX"

        fun fromUiState(state: CalculatorUiState): CalculatorSessionSnapshot {
            val (lNum, lDen) = encodeNumeric(state.lastResult)
            val (aNum, aDen) = encodeNumeric(state.ans)
            val (mNum, mDen) = encodeNumeric(state.memory)
            return CalculatorSessionSnapshot(
                expression = state.expression,
                lastResultNum = lNum,
                lastResultDen = lDen,
                isEditing = state.isEditing,
                ansNum = aNum,
                ansDen = aDen,
                memoryNum = mNum,
                memoryDen = mDen,
                displayMode = state.displayMode.name,
                showFullPrecision = state.showFullPrecision,
                errorMessage = state.errorMessage,
            )
        }

        private fun encodeNumeric(value: NumericValue?): Pair<String?, String?> = when (value) {
            null -> Pair(null, null)
            is ExactNumber -> Pair(value.numerator.toString(), value.denominator.toString())
            is ApproxDecimal -> Pair(value.value.toString(), APPROX_MARKER)
        }

        private fun decodeNumeric(num: String?, den: String?): NumericValue? {
            if (num == null || den == null) return null
            return try {
                if (den == APPROX_MARKER) {
                    val res = ApproxDecimal.of(BigDecimal(num), ComputationBudget(), ApproxReason.APPROXIMATE_INPUT)
                    (res as? MathResult.Success)?.value
                } else {
                    ExactNumber.of(BigInteger(num), BigInteger(den))
                }
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

internal fun normalizeDisplayExpression(expression: String): String =
    expression.replace('*', '×')

/**
 * Sanitizza il testo incollato senza alterarne il significato matematico:
 * - elimina solo spazi/a-capo ai bordi esterni;
 * - trasforma eventuali a-capo/tab interni in spazi singoli;
 * - normalizza '*' in '×' per coerenza visiva con il tastierino.
 */
internal fun sanitizePastedText(raw: String): String {
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        when (ch) {
            '\r', '\n', '\t' -> sb.append(' ')
            '*' -> sb.append('×')
            else -> sb.append(ch)
        }
    }
    return sb.toString().trim()
}

/**
 * Controller dell'interfaccia calcolatrice.
 *
 * Delega interamente parsing e valutazione a [ExactEvaluator] su un [workerExecutor]
 * separato dal thread dell'interfaccia, con annullamento cooperativo delle richieste superate.
 * Non legge mai [clipboardGateway] senza un'azione esplicita dell'utente e non esegue mai
 * automaticamente il contenuto incollato.
 */
class CalculatorController(
    private val budget: ComputationBudget = ComputationBudget(),
    private val workerExecutor: Executor,
    private val uiExecutor: Executor,
    private val displayModeStorage: DisplayModeStorage = InMemoryDisplayModeStorage(),
    private val clipboardGateway: ClipboardGateway = InMemoryClipboardGateway(),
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
        val combined = state.expression + normalized
        if (combined.length > budget.maxInputChars) {
            updateState(
                state.copy(
                    errorMessage = "Espressione troppo lunga (massimo ${budget.maxInputChars} caratteri).",
                    statusMessage = null,
                    isCalculating = false,
                ),
            )
            return
        }
        updateState(
            state.copy(
                expression = combined,
                isEditing = true,
                errorMessage = null,
                statusMessage = null,
                isCalculating = false,
            ),
        )
    }

    /**
     * Aggiorna l'espressione a seguito di modifica diretta nel campo testo (es. menu contestuale
     * Android Incolla/Taglia o posizionamento cursore). Non esegue mai la valutazione automatica.
     */
    fun replaceExpression(newExpression: String) {
        cancelRunning()
        val cleaned = buildString(newExpression.length) {
            for (ch in newExpression) {
                when (ch) {
                    '\r', '\n', '\t' -> append(' ')
                    '*' -> append('×')
                    else -> append(ch)
                }
            }
        }
        if (cleaned.length > budget.maxInputChars) {
            updateState(
                state.copy(
                    errorMessage = "Testo troppo lungo da incollare (massimo ${budget.maxInputChars} caratteri).",
                    statusMessage = null,
                    isCalculating = false,
                ),
            )
            return
        }
        updateState(
            state.copy(
                expression = cleaned,
                isEditing = true,
                errorMessage = null,
                statusMessage = null,
                isCalculating = false,
            ),
        )
    }

    /**
     * Legge esplicitamente gli appunti di sistema e aggiunge il contenuto all'espressione corrente
     * senza eseguire il calcolo. Preserva l'espressione esistente in caso di appunti vuoti,
     * contenuto non testuale o superamento del limite di lunghezza.
     */
    fun pasteFromClipboard() {
        when (val read = clipboardGateway.readText()) {
            ClipboardReadResult.Empty -> {
                updateState(state.copy(statusMessage = "Appunti vuoti."))
            }

            ClipboardReadResult.NonText -> {
                updateState(state.copy(statusMessage = "Contenuto negli appunti non testuale."))
            }

            is ClipboardReadResult.Text -> {
                val sanitized = sanitizePastedText(read.value)
                if (sanitized.isEmpty()) {
                    updateState(state.copy(statusMessage = "Appunti vuoti."))
                    return
                }
                val combined = state.expression + sanitized
                if (combined.length > budget.maxInputChars) {
                    updateState(
                        state.copy(
                            errorMessage = "Testo troppo lungo da incollare (massimo ${budget.maxInputChars} caratteri).",
                            statusMessage = null,
                        ),
                    )
                    return
                }
                cancelRunning()
                updateState(
                    state.copy(
                        expression = combined,
                        isEditing = true,
                        errorMessage = null,
                        statusMessage = "Espressione incollata.",
                        isCalculating = false,
                    ),
                )
            }
        }
    }

    /** Copia l'espressione corrente negli appunti di sistema. */
    fun copyExpression() {
        val expr = state.expression
        if (expr.isEmpty()) {
            updateState(state.copy(statusMessage = "Nessuna espressione da copiare."))
            return
        }
        val ok = clipboardGateway.writeText("Espressione", expr)
        updateState(
            state.copy(
                statusMessage = if (ok) "Espressione copiata." else "Impossibile copiare negli appunti.",
            ),
        )
    }

    /**
     * Copia il risultato visualizzato negli appunti come testo utilizzabile anche da altre app
     * (rimuovendo l'eventuale prefisso visivo `≈`).
     */
    fun copyResult() {
        val res = state.result
        if (res.isEmpty()) {
            updateState(state.copy(statusMessage = "Nessun risultato da copiare."))
            return
        }
        val plain = res.removePrefix("≈")
        val ok = clipboardGateway.writeText("Risultato", plain)
        updateState(
            state.copy(
                statusMessage = if (ok) "Risultato copiato." else "Impossibile copiare negli appunti.",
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
                statusMessage = null,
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
                lastResult = null,
                isEditing = true,
                errorMessage = null,
                statusMessage = null,
                isCalculating = false,
            ),
        )
    }

    /** Alterna la modalità di visualizzazione DEC ↔ FRAZ senza alterare i valori interni. */
    fun toggleDisplayMode() {
        val nextMode = when (state.displayMode) {
            DisplayMode.DEC -> DisplayMode.FRAZ
            DisplayMode.FRAZ -> DisplayMode.DEC
        }
        setDisplayMode(nextMode)
    }

    fun setDisplayMode(mode: DisplayMode) {
        displayModeStorage.save(mode)
        val last = state.lastResult
        if (last == null) {
            updateState(state.copy(displayMode = mode, statusMessage = null))
            return
        }
        val formatted = ExactResultFormatter.format(
            value = last,
            mode = mode,
            approxSignificantDigits = approxDigitsFor(state.showFullPrecision),
        )
        if (formatted != null) {
            updateState(
                state.copy(
                    displayMode = mode,
                    result = formatted,
                    errorMessage = null,
                    statusMessage = null,
                ),
            )
        } else {
            updateState(
                state.copy(
                    displayMode = mode,
                    result = "",
                    errorMessage = "Risultato troppo lungo da visualizzare.",
                    statusMessage = null,
                ),
            )
        }
    }

    /**
     * Alterna la visualizzazione dei risultati approssimati tra 10 e 34 cifre significative
     * senza ricalcolare e senza alterare `Ans`, `M` o la provenienza del risultato.
     */
    fun togglePrecisionMode() {
        val nextFull = !state.showFullPrecision
        val last = state.lastResult
        if (last == null) {
            updateState(state.copy(showFullPrecision = nextFull, statusMessage = null))
            return
        }
        val formatted = ExactResultFormatter.format(
            value = last,
            mode = state.displayMode,
            approxSignificantDigits = approxDigitsFor(nextFull),
        )
        if (formatted != null) {
            updateState(
                state.copy(
                    showFullPrecision = nextFull,
                    result = formatted,
                    errorMessage = null,
                    statusMessage = null,
                ),
            )
        } else {
            updateState(
                state.copy(
                    showFullPrecision = nextFull,
                    result = "",
                    errorMessage = "Risultato troppo lungo da visualizzare.",
                    statusMessage = null,
                ),
            )
        }
    }

    /** Aggiorna la memoria M (preservata su rotazione e cambio DEC/FRAZ). */
    fun setMemory(value: NumericValue?) {
        updateState(state.copy(memory = value))
    }

    fun evaluate() {
        val expr = state.expression
        val env = EvaluationEnvironment(
            angleUnit = state.angleUnit,
            ans = state.ans,
            memory = state.memory,
        )
        cancelRunning()

        val requestId = requestCounter.incrementAndGet()
        val token = CancellationToken()
        activeToken = token

        updateState(
            state.copy(
                errorMessage = null,
                statusMessage = null,
                isCalculating = true,
            ),
        )

        workerExecutor.execute {
            val context = ExecutionContext(budget = budget, cancellation = token)
            val outcome = ScientificEvaluator.evaluate(expr, env, context)

            uiExecutor.execute {
                if (requestCounter.get() != requestId) return@execute
                when (outcome) {
                    is MathResult.Success -> {
                        val value = outcome.value
                        val formatted = ExactResultFormatter.format(
                            value = value,
                            mode = state.displayMode,
                            approxSignificantDigits = approxDigitsFor(state.showFullPrecision),
                        )
                        if (formatted != null) {
                            updateState(
                                state.copy(
                                    result = formatted,
                                    lastResult = value,
                                    isEditing = false,
                                    ans = value,
                                    errorMessage = null,
                                    statusMessage = null,
                                    isCalculating = false,
                                ),
                            )
                        } else {
                            updateState(
                                state.copy(
                                    result = "",
                                    lastResult = value,
                                    isEditing = false,
                                    ans = value,
                                    errorMessage = "Risultato troppo lungo da visualizzare.",
                                    statusMessage = null,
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
                                    lastResult = null,
                                    isEditing = true,
                                    errorMessage = ErrorFormatter.format(outcome.error),
                                    statusMessage = null,
                                    isCalculating = false,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun approxDigitsFor(showFull: Boolean): Int =
        if (showFull) {
            ExactResultFormatter.EXTENDED_APPROX_SIGNIFICANT_DIGITS
        } else {
            ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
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
