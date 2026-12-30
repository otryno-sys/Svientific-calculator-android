package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.expression.EvaluationEnvironment
import io.github.otrynosys.calcolatrice.expression.ScientificEvaluator
import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.EvaluationTrace
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.TraceLevel
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import io.github.otrynosys.calcolatrice.number.NumericArithmetic
import io.github.otrynosys.calcolatrice.number.NumericValue
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

/** Voce immutabile della cronologia dei calcoli della sessione. */
data class CalculationHistoryEntry(
    val expression: String,
    val result: String,
)

/** Snapshot dell'ambiente esatto usato nell'ultima valutazione (per il Procedimento). */
data class LastEvaluationContext(
    val expression: String,
    val env: EvaluationEnvironment,
    val displayMode: DisplayMode,
    val showFullPrecision: Boolean,
)

data class CalculatorUiState(
    val expression: String = "",
    val result: String = "",
    val lastResult: NumericValue? = null,
    val isEditing: Boolean = true,
    val ans: NumericValue? = null,
    val memory: NumericValue? = null,
    val displayMode: DisplayMode = DisplayMode.DEC,
    val showFullPrecision: Boolean = false,
    val precisionDigits: Int = if (showFullPrecision) {
        ExactResultFormatter.EXTENDED_APPROX_SIGNIFICANT_DIGITS
    } else {
        ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
    },
    val angleUnit: AngleUnit = AngleUnit.RADIANS,
    val history: List<CalculationHistoryEntry> = emptyList(),
    val isProcedureVisible: Boolean = false,
    val traceLevel: TraceLevel = TraceLevel.ESSENTIAL,
    val procedureTrace: EvaluationTrace? = null,
    val isTracingProcedure: Boolean = false,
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
    val angleUnit: String = AngleUnit.RADIANS.name,
    val historyExpressions: List<String> = emptyList(),
    val historyResults: List<String> = emptyList(),
    val traceLevel: String = TraceLevel.ESSENTIAL.name,
    val errorMessage: String? = null,
    val precisionDigits: Int? = null,
) {
    fun toUiState(): CalculatorUiState {
        val mode = if (displayMode == DisplayMode.FRAZ.name) DisplayMode.FRAZ else DisplayMode.DEC
        val unit = if (angleUnit == AngleUnit.DEGREES.name) AngleUnit.DEGREES else AngleUnit.RADIANS
        val level = TraceLevel.entries.firstOrNull { it.name == traceLevel } ?: TraceLevel.ESSENTIAL
        val lastValue = decodeNumeric(lastResultNum, lastResultDen)
        val sigDigits = if (precisionDigits != null && precisionDigits in ComputationBudget.PRECISION_PRESETS) {
            precisionDigits
        } else if (showFullPrecision) {
            ExactResultFormatter.EXTENDED_APPROX_SIGNIFICANT_DIGITS
        } else {
            ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
        }
        val formattedResult = if (lastValue != null) {
            ExactResultFormatter.format(
                value = lastValue,
                mode = mode,
                maxDisplayChars = maxOf(ExactResultFormatter.DEFAULT_MAX_DISPLAY_CHARS, sigDigits + 64),
                approxSignificantDigits = sigDigits,
            ) ?: ""
        } else {
            ""
        }
        val historyCount = minOf(historyExpressions.size, historyResults.size)
        val restoredHistory = List(historyCount) { idx ->
            CalculationHistoryEntry(
                expression = normalizeDisplayExpression(historyExpressions[idx]),
                result = historyResults[idx],
            )
        }
        return CalculatorUiState(
            expression = normalizeDisplayExpression(expression),
            result = formattedResult,
            lastResult = lastValue,
            isEditing = isEditing,
            ans = decodeNumeric(ansNum, ansDen),
            memory = decodeNumeric(memoryNum, memoryDen),
            displayMode = mode,
            showFullPrecision = sigDigits > ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS,
            precisionDigits = sigDigits,
            angleUnit = unit,
            history = restoredHistory,
            traceLevel = level,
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
                angleUnit = state.angleUnit.name,
                historyExpressions = state.history.map { it.expression },
                historyResults = state.history.map { it.result },
                traceLevel = state.traceLevel.name,
                errorMessage = state.errorMessage,
                precisionDigits = state.precisionDigits,
            )
        }

        private fun encodeNumeric(value: NumericValue?): Pair<String?, String?> = when (value) {
            null -> Pair(null, null)
            is ExactNumber -> Pair(value.numerator.toString(), value.denominator.toString())
            is ApproxDecimal -> Pair(
                value.value.toString(),
                "$APPROX_MARKER|${value.absError}|${value.precision}|${value.effectiveDigits}|${value.workingPrecision}",
            )
        }

        private fun decodeNumeric(num: String?, den: String?): NumericValue? {
            if (num == null || den == null) return null
            return try {
                when {
                    den == APPROX_MARKER -> {
                        val res = ApproxDecimal.of(BigDecimal(num), ComputationBudget(), ApproxReason.APPROXIMATE_INPUT)
                        (res as? MathResult.Success)?.value
                    }
                    den.startsWith("$APPROX_MARKER|") -> {
                        val parts = den.split('|')
                        if (parts.size >= 5) {
                            ApproxDecimal.restore(
                                value = BigDecimal(num),
                                absError = BigDecimal(parts[1]),
                                precision = parts[2].toInt(),
                                effectiveDigits = parts[3].toInt(),
                                workingPrecision = parts[4].toInt(),
                            )
                        } else {
                            val res = ApproxDecimal.of(BigDecimal(num), ComputationBudget(), ApproxReason.APPROXIMATE_INPUT)
                            (res as? MathResult.Success)?.value
                        }
                    }
                    else -> ExactNumber.of(BigInteger(num), BigInteger(den))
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
    private val traceRequestCounter = AtomicLong(0L)

    @Volatile
    private var activeToken: CancellationToken? = null

    @Volatile
    private var activeTraceToken: CancellationToken? = null

    @Volatile
    private var lastEvaluationContext: LastEvaluationContext? = null

    @Volatile
    var state: CalculatorUiState = initialState ?: run {
        val loadedPrecision = displayModeStorage.loadPrecisionDigits()
        CalculatorUiState(
            displayMode = displayModeStorage.load(),
            angleUnit = displayModeStorage.loadAngleUnit(),
            showFullPrecision = loadedPrecision > ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS,
            precisionDigits = loadedPrecision,
        )
    }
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

    /**
     * Copia il procedimento matematico corrente negli appunti nel livello selezionato
     * senza ricalcolare e senza alterare risultato, `Ans`, `M` o cronologia.
     */
    fun copyProcedure() {
        val trace = state.procedureTrace
        if (trace == null) {
            updateState(state.copy(statusMessage = "Nessun procedimento da copiare."))
            return
        }
        val text = ProcedureFormatter.formatPlainText(
            trace = trace,
            level = state.traceLevel,
            finalResult = state.result,
            errorMessage = state.errorMessage,
        )
        val ok = clipboardGateway.writeText("Procedimento", text)
        updateState(
            state.copy(
                statusMessage = if (ok) "Procedimento copiato." else "Impossibile copiare negli appunti.",
            ),
        )
    }

    fun backspace() {
        cancelRunning()
        val current = state.expression
        val next = if (current.isEmpty()) {
            ""
        } else {
            val matchedToken = BACKSPACE_TOKENS.firstOrNull { current.endsWith(it) }
            if (matchedToken != null) {
                current.dropLast(matchedToken.length)
            } else {
                current.dropLast(1)
            }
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
        cancelTraceRunning()
        lastEvaluationContext = null
        updateState(
            state.copy(
                expression = "",
                result = "",
                lastResult = null,
                isEditing = true,
                isProcedureVisible = false,
                procedureTrace = null,
                isTracingProcedure = false,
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
            maxDisplayChars = maxDisplayCharsFor(state.precisionDigits),
            approxSignificantDigits = state.precisionDigits,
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
        val nextDigits = approxDigitsFor(nextFull)
        setPrecisionPreset(nextDigits, reevaluateIfNeeded = false)
    }

    /**
     * Cicla la precisione decimale configurata sui preset ufficiali:
     * `10 → 34 → 100 → 1.000 → 5.000 → 10.000 → 50.000 → 100.000 → 10`.
     * Da 10 a 34 riformatta senza ricalcolare; per preset superiori alla precisione del risultato
     * memorizzato, ricalcola con il nuovo budget.
     */
    fun cyclePrecisionPreset() {
        val presets = ComputationBudget.PRECISION_PRESETS
        val idx = presets.indexOf(state.precisionDigits)
        val nextDigits = if (idx < 0) presets.first() else presets[(idx + 1) % presets.size]
        setPrecisionPreset(nextDigits, reevaluateIfNeeded = true)
    }

    fun setPrecisionPreset(digits: Int, reevaluateIfNeeded: Boolean = true) {
        val sanitized = if (digits in ComputationBudget.PRECISION_PRESETS) {
            digits
        } else {
            ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
        }
        displayModeStorage.savePrecisionDigits(sanitized)
        val nextFull = sanitized > ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
        val last = state.lastResult
        if (last == null) {
            updateState(
                state.copy(
                    showFullPrecision = nextFull,
                    precisionDigits = sanitized,
                    statusMessage = null,
                ),
            )
            return
        }
        if (reevaluateIfNeeded && last is ApproxDecimal && last.precision < sanitized && lastEvaluationContext != null) {
            updateState(
                state.copy(
                    showFullPrecision = nextFull,
                    precisionDigits = sanitized,
                    statusMessage = null,
                ),
            )
            evaluate()
            return
        }
        val formatted = ExactResultFormatter.format(
            value = last,
            mode = state.displayMode,
            maxDisplayChars = maxDisplayCharsFor(sanitized),
            approxSignificantDigits = sanitized,
        )
        if (formatted != null) {
            updateState(
                state.copy(
                    showFullPrecision = nextFull,
                    precisionDigits = sanitized,
                    result = formatted,
                    errorMessage = null,
                    statusMessage = null,
                ),
            )
        } else {
            updateState(
                state.copy(
                    showFullPrecision = nextFull,
                    precisionDigits = sanitized,
                    result = "",
                    errorMessage = "Risultato troppo lungo da visualizzare.",
                    statusMessage = null,
                ),
            )
        }
    }

    /** Alterna l'unità angolare RAD ↔ DEG senza alterare espressione, `Ans` o `M`. */
    fun toggleAngleUnit() {
        val nextUnit = when (state.angleUnit) {
            AngleUnit.RADIANS -> AngleUnit.DEGREES
            AngleUnit.DEGREES -> AngleUnit.RADIANS
        }
        displayModeStorage.saveAngleUnit(nextUnit)
        val label = if (nextUnit == AngleUnit.RADIANS) "Radianti (RAD)" else "Gradi (DEG)"
        updateState(state.copy(angleUnit = nextUnit, statusMessage = "Angoli: $label."))
    }

    /** Inserisce `Ans` nell'espressione corrente se è presente un risultato precedente. */
    fun insertAns() {
        if (state.ans == null) {
            updateState(state.copy(statusMessage = "Nessun risultato precedente (Ans)."))
            return
        }
        append("Ans")
    }

    /** Azzera la memoria `M` (`MC`). */
    fun memoryClear() {
        updateState(state.copy(memory = null, statusMessage = "Memoria cancellata."))
    }

    /** Richiama la memoria `M` nell'espressione corrente (`MR`). */
    fun memoryRecall() {
        if (state.memory == null) {
            updateState(state.copy(statusMessage = "Memoria vuota."))
            return
        }
        append("M")
    }

    /** Somma l'ultimo risultato alla memoria `M` (`M+`) con aritmetica esatta/decimale del motore. */
    fun memoryAdd() = updateMemoryWith(subtract = false)

    /** Sottrae l'ultimo risultato dalla memoria `M` (`M-`) con aritmetica esatta/decimale del motore. */
    fun memorySubtract() = updateMemoryWith(subtract = true)

    private fun updateMemoryWith(subtract: Boolean) {
        val value = state.lastResult
        if (value == null) {
            updateState(state.copy(statusMessage = "Nessun risultato da memorizzare."))
            return
        }
        val current = state.memory ?: ExactInteger.ZERO
        val ctx = ExecutionContext(budget = effectiveBudget())
        val op = if (subtract) {
            io.github.otrynosys.calcolatrice.expression.BinaryOp.SUB
        } else {
            io.github.otrynosys.calcolatrice.expression.BinaryOp.ADD
        }
        val outcome = ScientificEvaluator.evaluateBinaryOp(op, current, value, ctx)
        when (outcome) {
            is MathResult.Success -> {
                val msg = if (subtract) "Sottratto da M." else "Aggiunto a M."
                updateState(state.copy(memory = outcome.value, statusMessage = msg, errorMessage = null))
            }

            is MathResult.Failure -> {
                updateState(
                    state.copy(
                        isEditing = true,
                        errorMessage = ErrorFormatter.format(outcome.error),
                        statusMessage = null,
                    ),
                )
            }
        }
    }

    /** Ripristina un'espressione dalla cronologia senza eseguirla automaticamente. */
    fun restoreFromHistory(entry: CalculationHistoryEntry) {
        cancelRunning()
        updateState(
            state.copy(
                expression = normalizeDisplayExpression(entry.expression),
                isEditing = true,
                errorMessage = null,
                statusMessage = "Espressione ripristinata dalla cronologia.",
                isCalculating = false,
            ),
        )
    }

    /** Svuota la cronologia della sessione corrente. */
    fun clearHistory() {
        updateState(state.copy(history = emptyList(), statusMessage = "Cronologia svuotata."))
    }

    /** Apre o chiude il pannello Procedimento; all'apertura avvia la traccia on-demand senza alterare risultato, Ans, M o cronologia. */
    fun toggleProcedurePanel() {
        if (state.isProcedureVisible) {
            closeProcedurePanel()
            return
        }
        val snapshotCtx = lastEvaluationContext
        val targetExpr = snapshotCtx?.expression ?: state.expression
        if (targetExpr.isBlank()) {
            updateState(state.copy(statusMessage = "Inserisci o calcola un'espressione per il procedimento."))
            return
        }
        if (state.procedureTrace != null && state.procedureTrace?.expression == targetExpr) {
            updateState(state.copy(isProcedureVisible = true, statusMessage = null))
            return
        }
        requestProcedure(snapshotCtx)
    }

    /** Chiude il pannello Procedimento senza alterare alcun dato di calcolo. */
    fun closeProcedurePanel() {
        cancelTraceRunning()
        updateState(state.copy(isProcedureVisible = false, isTracingProcedure = false))
    }

    /** Cambia il livello di dettaglio del procedimento (Essenziale / Completo / Tecnico) senza ricalcolare. */
    fun setTraceLevel(level: TraceLevel) {
        updateState(state.copy(traceLevel = level))
    }

    private fun requestProcedure(snapshotCtx: LastEvaluationContext?) {
        val expr = snapshotCtx?.expression ?: state.expression
        val env = snapshotCtx?.env ?: EvaluationEnvironment(
            angleUnit = state.angleUnit,
            ans = state.ans,
            memory = state.memory,
        )
        val activeBudget = effectiveBudget()
        cancelTraceRunning()
        val traceId = traceRequestCounter.incrementAndGet()
        val token = CancellationToken()
        activeTraceToken = token

        updateState(
            state.copy(
                isProcedureVisible = true,
                isTracingProcedure = true,
                statusMessage = null,
            ),
        )

        workerExecutor.execute {
            val traced = ScientificEvaluator.evaluateWithTrace(
                input = expr,
                env = env,
                budget = activeBudget,
                cancellation = token,
            )
            uiExecutor.execute {
                if (traceRequestCounter.get() != traceId) return@execute
                updateState(
                    state.copy(
                        procedureTrace = traced.trace,
                        isTracingProcedure = false,
                    ),
                )
            }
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
        val evalSnapshot = LastEvaluationContext(
            expression = expr,
            env = env,
            displayMode = state.displayMode,
            showFullPrecision = state.showFullPrecision,
        )
        val activeBudget = effectiveBudget()
        cancelRunning()
        cancelTraceRunning()

        val requestId = requestCounter.incrementAndGet()
        val token = CancellationToken()
        activeToken = token

        updateState(
            state.copy(
                errorMessage = null,
                statusMessage = null,
                procedureTrace = null,
                isTracingProcedure = false,
                isCalculating = true,
            ),
        )

        workerExecutor.execute {
            val context = ExecutionContext(budget = activeBudget, cancellation = token)
            val outcome = ScientificEvaluator.evaluate(expr, env, context)

            uiExecutor.execute {
                if (requestCounter.get() != requestId) return@execute
                when (outcome) {
                    is MathResult.Success -> {
                        lastEvaluationContext = evalSnapshot
                        val value = outcome.value
                        val formatted = ExactResultFormatter.format(
                            value = value,
                            mode = state.displayMode,
                            maxDisplayChars = maxDisplayCharsFor(state.precisionDigits),
                            approxSignificantDigits = state.precisionDigits,
                        )
                        if (formatted != null) {
                            val newEntry = CalculationHistoryEntry(
                                expression = normalizeDisplayExpression(expr),
                                result = formatted,
                            )
                            val updatedHistory = if (state.history.firstOrNull() == newEntry) {
                                state.history
                            } else {
                                (listOf(newEntry) + state.history).take(MAX_HISTORY_ENTRIES)
                            }
                            updateState(
                                state.copy(
                                    result = formatted,
                                    lastResult = value,
                                    isEditing = false,
                                    ans = value,
                                    history = updatedHistory,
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
                            lastEvaluationContext = evalSnapshot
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

    private fun maxDisplayCharsFor(digits: Int): Int =
        maxOf(ExactResultFormatter.DEFAULT_MAX_DISPLAY_CHARS, digits + 64)

    private fun effectiveBudget(): ComputationBudget {
        val targetPrecision = maxOf(budget.decimalPrecision, state.precisionDigits)
            .coerceAtMost(ComputationBudget.MAX_EXTENDED_DECIMAL_PRECISION)
        return if (targetPrecision == budget.decimalPrecision) {
            budget
        } else {
            val targetWorkingCap = if (targetPrecision <= ComputationBudget.MAX_ADAPTIVE_WORKING_PRECISION - 64) {
                maxOf(budget.maxAdaptiveWorkingPrecision, ComputationBudget.MAX_ADAPTIVE_WORKING_PRECISION)
            } else {
                (targetPrecision + 64).coerceAtMost(ComputationBudget.MAX_EXTENDED_WORKING_PRECISION)
            }
            val targetTimeout = if (targetPrecision >= 10_000) {
                maxOf(budget.timeoutMillis, 30_000L)
            } else {
                budget.timeoutMillis
            }
            ComputationBudget(
                maxInputChars = budget.maxInputChars,
                maxTokens = budget.maxTokens,
                maxParserRecursionDepth = budget.maxParserRecursionDepth,
                maxAstHeight = budget.maxAstHeight,
                maxAstNodes = budget.maxAstNodes,
                maxAbsExponent = budget.maxAbsExponent,
                maxDecimalScale = budget.maxDecimalScale,
                maxExactIntegerBits = budget.maxExactIntegerBits,
                maxExactRationalBits = budget.maxExactRationalBits,
                decimalPrecision = targetPrecision,
                maxIterations = budget.maxIterations,
                timeoutMillis = targetTimeout,
                maxTraceSteps = budget.maxTraceSteps,
                maxAdaptiveWorkingPrecision = targetWorkingCap,
            )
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

    private fun cancelTraceRunning() {
        traceRequestCounter.incrementAndGet()
        activeTraceToken?.cancel()
        activeTraceToken = null
    }

    private fun updateState(newState: CalculatorUiState) {
        state = newState
        onStateChanged(newState)
    }

    companion object {
        const val MAX_HISTORY_ENTRIES: Int = 50

        /** Token di funzione/operatore eliminabili in blocco con un singolo tap di Canc (dal più lungo). */
        private val BACKSPACE_TOKENS: List<String> = listOf(
            "asinh(",
            "acosh(",
            "atanh(",
            " mod ",
            "asin(",
            "acos(",
            "atan(",
            "sinh(",
            "cosh(",
            "tanh(",
            "sqrt(",
            "cbrt(",
            "log2(",
            "comb(",
            "perm(",
            "sin(",
            "cos(",
            "tan(",
            "abs(",
            "exp(",
            "log(",
            "nCr(",
            "nPr(",
            "ln(",
            "Ans",
            "phi",
        )
    }
}
