package io.github.otrynosys.calcolatrice.kernel

/** Indicatore di annullamento cooperativo, unico stato condiviso tra thread (v2.5 §6.2). */
class CancellationToken {
    @Volatile
    private var cancelled = false

    val isCancelled: Boolean get() = cancelled

    fun cancel() {
        cancelled = true
    }
}

/** Orologio monotono, sostituibile nei test. */
fun interface MonotonicClock {
    fun nanoTime(): Long

    companion object {
        val SYSTEM: MonotonicClock = MonotonicClock { System.nanoTime() }
    }
}

/**
 * Contesto di una singola esecuzione (v2.5 §9.2): budget, annullamento, tempo e contatori.
 *
 * Va creato per ogni esecuzione e non va condiviso tra esecuzioni. Non è thread-safe,
 * tranne l'annullamento tramite [CancellationToken].
 */
class ExecutionContext private constructor(
    val budget: ComputationBudget,
    val cancellation: CancellationToken,
    private val clock: MonotonicClock,
    val trace: TraceRecorder?,
    val workingPrecision: Int,
    private val startNanos: Long,
) {
    constructor(
        budget: ComputationBudget = ComputationBudget(),
        cancellation: CancellationToken = CancellationToken(),
        clock: MonotonicClock = MonotonicClock.SYSTEM,
        trace: TraceRecorder? = null,
        workingPrecision: Int = budget.decimalPrecision + DEFAULT_GUARD_DIGITS,
    ) : this(
        budget = budget,
        cancellation = cancellation,
        clock = clock,
        trace = trace,
        workingPrecision = workingPrecision.coerceIn(budget.decimalPrecision, budget.maxAdaptiveWorkingPrecision),
        startNanos = clock.nanoTime(),
    )

    private val timeoutNanos = budget.timeoutMillis * 1_000_000L

    var tokensRegistered: Int = 0
        private set

    var astNodesRegistered: Int = 0
        private set

    /**
     * Precisione di lavoro suggerita durante una valutazione quando si rileva un divario
     * d'esponente o una cancellazione numerica che eccede [workingPrecision].
     */
    var suggestedWorkingPrecision: Int = workingPrecision
        private set

    /** Registra un fabbisogno stimato di cifre di lavoro (non limita qui al tetto, per rilevare il superamento). */
    fun noteRequiredWorkingPrecision(requiredDigits: Int) {
        if (requiredDigits > suggestedWorkingPrecision) {
            suggestedWorkingPrecision = requiredDigits
        }
    }

    /**
     * Crea un contesto derivato per un retry adattivo condividendo la stessa scadenza temporale
     * (`startNanos`), lo stesso [CancellationToken] e lo stesso [budget].
     */
    fun withWorkingPrecision(
        newWorkingPrecision: Int,
        newTrace: TraceRecorder? = trace,
    ): ExecutionContext = ExecutionContext(
        budget = budget,
        cancellation = cancellation,
        clock = clock,
        trace = newTrace,
        workingPrecision = newWorkingPrecision.coerceIn(budget.decimalPrecision, budget.maxAdaptiveWorkingPrecision),
        startNanos = startNanos,
    )

    /** Punto di controllo cooperativo: annullamento e tempo. Restituisce l'errore o `null`. */
    fun checkpoint(): MathError? {
        if (cancellation.isCancelled) return MathError.Cancelled
        if (clock.nanoTime() - startNanos > timeoutNanos) {
            return MathError.TimeoutExceeded(budget.timeoutMillis)
        }
        return null
    }

    /** Conteggia un token; restituisce l'errore se il limite è superato. */
    fun registerToken(position: Int): MathError? {
        if (tokensRegistered >= budget.maxTokens) {
            return MathError.BudgetExceeded(BudgetResource.TOKENS, budget.maxTokens.toLong(), position)
        }
        tokensRegistered++
        return null
    }

    /** Conteggia un nodo dell'AST; restituisce l'errore se il limite è superato. */
    fun registerAstNode(position: Int): MathError? {
        if (astNodesRegistered >= budget.maxAstNodes) {
            return MathError.BudgetExceeded(BudgetResource.AST_NODES, budget.maxAstNodes.toLong(), position)
        }
        astNodesRegistered++
        return null
    }

    companion object {
        /** Cifre di guardia predefinite rispetto a `budget.decimalPrecision`. */
        const val DEFAULT_GUARD_DIGITS: Int = 16
    }
}
