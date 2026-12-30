package io.github.otrynosys.calcolatrice.kernel

/** Livello di dettaglio per la visualizzazione del procedimento matematico (Incarico 010 Fase B). */
enum class TraceLevel {
    /** Trasformazioni principali, identità riconosciute, risultati intermedi significativi e risultato finale. */
    ESSENTIAL,

    /** Tutte le operazioni realmente eseguite dal valutatore, con provenienza esatta/approssimata. */
    COMPLETE,

    /** Dettagli tecnici reali: tipo numerico, Provenance, ApproxReason, precisione di lavoro, guardia, arrotondamento e riduzione trig. */
    TECHNICAL,
}

/** Categoria del singolo passaggio registrato durante la valutazione. */
enum class StepCategory {
    CONSTANT,
    ARITHMETIC,
    FACTORIAL,
    FUNCTION,
    EXACT_SPECIAL,
    IDENTITY,
    ERROR,
}

/** Informazioni reali sulla riduzione dell'argomento trigonometrico in radianti. */
data class TrigReductionInfo(
    val piDigits: Int,
    val quotientDigits: Int,
    val reducedArgument: String,
    val remainingReliableDigits: Int,
    val angleUnit: AngleUnit,
)

/** Singolo passaggio immutabile realmente eseguito dal motore matematico. */
data class EvaluationStep(
    val index: Int,
    val category: StepCategory,
    val expression: String,
    val resultText: String,
    val description: String,
    val essential: Boolean,
    val exactness: Exactness? = null,
    val approxReason: ApproxReason? = null,
    val internalType: String? = null,
    val requestedPrecision: Int? = null,
    val workingPrecision: Int? = null,
    val guardDigits: Int? = null,
    val effectiveDigits: Int? = null,
    val uncertaintyText: String? = null,
    val roundingMode: String? = null,
    val trigReduction: TrigReductionInfo? = null,
    val error: MathError? = null,
)

/** Traccia immutabile del procedimento matematico prodotto da una valutazione. */
data class EvaluationTrace(
    val expression: String,
    val steps: List<EvaluationStep>,
    val truncated: Boolean,
    val maxSteps: Int,
    val requestedPrecision: Int? = null,
    val finalWorkingPrecision: Int? = null,
    val adaptiveRetries: Int = 0,
) {
    /** Filtra i passaggi in base al [TraceLevel] senza rieseguire il calcolo. */
    fun stepsFor(level: TraceLevel): List<EvaluationStep> = when (level) {
        TraceLevel.ESSENTIAL -> {
            val lastIndex = steps.lastOrNull()?.index
            steps.filter { it.essential || it.index == lastIndex }
        }

        TraceLevel.COMPLETE, TraceLevel.TECHNICAL -> steps
    }
}

/**
 * Registratore opt-in dei passaggi di valutazione.
 *
 * Viene istanziato esclusivamente quando l'utente richiede il procedimento; nella valutazione
 * normale `ExecutionContext.trace` è `null` e non viene allocato alcuno step.
 */
class TraceRecorder(
    val maxSteps: Int = DEFAULT_MAX_STEPS,
) {
    init {
        require(maxSteps > 0) { "maxSteps deve essere positivo" }
    }

    private val recorded = ArrayList<EvaluationStep>()
    private var totalRecordedCount: Int = 0

    var truncated: Boolean = false
        private set

    var requestedPrecision: Int? = null
        private set

    var finalWorkingPrecision: Int? = null
        private set

    var adaptiveRetries: Int = 0
        private set

    /** Informazione tecnica prodotta da `ScientificFunctions.trigRadians` per la chiamata corrente. */
    var pendingTrigReduction: TrigReductionInfo? = null

    val size: Int get() = recorded.size

    fun setExecutionPrecision(requested: Int, working: Int, retries: Int = adaptiveRetries) {
        requestedPrecision = requested
        finalWorkingPrecision = working
        adaptiveRetries = retries
    }

    /**
     * Azzera i passaggi di un tentativo adattivo fallito prima della riesecuzione a precisione
     * superiore, evitando duplicazioni nella traccia finale (Incarico 013 Fase 6).
     */
    fun resetForAdaptiveRetry(retryCount: Int, newWorkingPrecision: Int) {
        recorded.clear()
        totalRecordedCount = 0
        truncated = false
        pendingTrigReduction = null
        adaptiveRetries = retryCount
        finalWorkingPrecision = newWorkingPrecision
    }

    fun consumeTrigReduction(): TrigReductionInfo? {
        val info = pendingTrigReduction
        pendingTrigReduction = null
        return info
    }

    fun record(
        category: StepCategory,
        expression: String,
        resultText: String,
        description: String,
        essential: Boolean,
        exactness: Exactness? = null,
        approxReason: ApproxReason? = null,
        internalType: String? = null,
        requestedPrecision: Int? = null,
        workingPrecision: Int? = null,
        guardDigits: Int? = null,
        effectiveDigits: Int? = null,
        uncertaintyText: String? = null,
        roundingMode: String? = null,
        trigReduction: TrigReductionInfo? = null,
        error: MathError? = null,
    ) {
        totalRecordedCount++
        val step = EvaluationStep(
            index = totalRecordedCount,
            category = category,
            expression = expression,
            resultText = resultText,
            description = description,
            essential = if (category == StepCategory.ERROR) true else essential,
            exactness = exactness,
            approxReason = approxReason,
            internalType = internalType,
            requestedPrecision = requestedPrecision,
            workingPrecision = workingPrecision,
            guardDigits = guardDigits,
            effectiveDigits = effectiveDigits,
            uncertaintyText = uncertaintyText,
            roundingMode = roundingMode,
            trigReduction = trigReduction,
            error = error,
        )
        if (recorded.size >= maxSteps) {
            truncated = true
            // Se lo step finale è un errore, sostituisce l'ultimo step per assicurare che
            // la causa dell'interruzione resti visibile anche su tracce troncate.
            if (category == StepCategory.ERROR && recorded.isNotEmpty()) {
                recorded[recorded.lastIndex] = step
            }
            return
        }
        recorded.add(step)
    }

    fun build(expression: String): EvaluationTrace = EvaluationTrace(
        expression = expression,
        steps = recorded.toList(),
        truncated = truncated,
        maxSteps = maxSteps,
        requestedPrecision = requestedPrecision,
        finalWorkingPrecision = finalWorkingPrecision,
        adaptiveRetries = adaptiveRetries,
    )

    companion object {
        const val DEFAULT_MAX_STEPS: Int = 500
    }
}
