package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.EvaluationTrace
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.StepCategory
import io.github.otrynosys.calcolatrice.kernel.TraceRecorder
import io.github.otrynosys.calcolatrice.kernel.UnsupportedFeature
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactArithmetic
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactRational
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import io.github.otrynosys.calcolatrice.number.NumericArithmetic
import io.github.otrynosys.calcolatrice.number.NumericValue
import io.github.otrynosys.calcolatrice.scientific.ScientificFunctions

/** Ambiente di valutazione (unità angolare e variabili di sessione opzionali). */
data class EvaluationEnvironment(
    val angleUnit: AngleUnit = AngleUnit.RADIANS,
    val ans: NumericValue? = null,
    val memory: NumericValue? = null,
)

/** Esito di una valutazione con traccia opt-in del procedimento matematico. */
data class TracedEvaluation(
    val result: MathResult<NumericValue>,
    val trace: EvaluationTrace,
)

/**
 * Valutatore scientifico completo sull'AST con visita post-ordine interamente iterativa
 * (v2.5 §6.2, §7 e allegato decisioni B1–B2).
 *
 * - Conserva i risultati razionali esatti ([ExactInteger], [ExactRational]) ogni volta che il
 *   risultato è matematicamente esatto (tabella §7.4 e casi esatti B2: `ln(e) = 1`, `sin`/`cos`/`tan`
 *   di multipli razionali espliciti di `π`, radici perfette, potenze razionali perfette).
 * - Usa [ApproxDecimal] (34 cifre predefinite, max 100) con `Provenance` esplicita per i risultati
 *   irrazionali o con operandi approssimati.
 * - Tracciamento del procedimento rigorosamente opt-in: quando `context.trace == null` non alloca
 *   alcun oggetto o stringa di tracciamento.
 */
object ScientificEvaluator {

    private const val MAX_ADAPTIVE_RETRIES = 4

    private enum class FrameKind { NORMAL, LN_OF_EXP, PYTHAGOREAN_TRIG, IDENTICAL_SUB }

    private class Frame(
        val node: SyntaxNode,
        var expanded: Boolean,
        val kind: FrameKind = FrameKind.NORMAL,
        val trigFn: String? = null,
    )

    fun evaluate(
        node: SyntaxNode,
        env: EvaluationEnvironment = EvaluationEnvironment(),
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> {
        val budget = context.budget
        val maxAdaptive = budget.maxAdaptiveWorkingPrecision
        var currentW = context.workingPrecision
        var attemptCtx = context
        var retries = 0

        while (true) {
            attemptCtx.trace?.setExecutionPrecision(
                requested = budget.decimalPrecision,
                working = currentW,
                retries = retries,
            )

            val passResult = evaluateSinglePass(node, env, attemptCtx)

            when (passResult) {
                is MathResult.Success -> {
                    val value = passResult.value
                    if (value !is ApproxDecimal) {
                        return passResult
                    }
                    when (val finalized = value.finalizeForOutput(budget)) {
                        is MathResult.Success -> return finalized
                        is MathResult.Failure -> {
                            val err = finalized.error
                            val canRetry = err is MathError.NumericalError &&
                                err.kind == io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind.PRECISION_LIMIT &&
                                currentW < maxAdaptive &&
                                retries < MAX_ADAPTIVE_RETRIES
                            if (canRetry) {
                                val nextW = chooseNextWorkingPrecision(currentW, attemptCtx.suggestedWorkingPrecision, maxAdaptive)
                                if (nextW > currentW) {
                                    retries++
                                    currentW = nextW
                                    attemptCtx.trace?.resetForAdaptiveRetry(retries, currentW)
                                    attemptCtx = attemptCtx.withWorkingPrecision(currentW, attemptCtx.trace)
                                    continue
                                }
                            }
                            attemptCtx.trace?.let { tr ->
                                val detail = "Precisione insufficiente anche a $currentW cifre di lavoro " +
                                    "(affidabili: ${value.effectiveDigits}, richieste: ${budget.decimalPrecision}, " +
                                    "incertezza: ${ApproxDecimal.formatUncertainty(value.absError)})"
                                recordErrorStep(tr, node, err, detail)
                            }
                            return finalized
                        }
                    }
                }

                is MathResult.Failure -> {
                    val err = passResult.error
                    val canRetry = err is MathError.NumericalError &&
                        err.kind == io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind.PRECISION_LIMIT &&
                        currentW < maxAdaptive &&
                        retries < MAX_ADAPTIVE_RETRIES
                    if (canRetry) {
                        val nextW = chooseNextWorkingPrecision(currentW, attemptCtx.suggestedWorkingPrecision, maxAdaptive)
                        if (nextW > currentW) {
                            retries++
                            currentW = nextW
                            attemptCtx.trace?.resetForAdaptiveRetry(retries, currentW)
                            attemptCtx = attemptCtx.withWorkingPrecision(currentW, attemptCtx.trace)
                            continue
                        }
                    }
                    return passResult
                }
            }
        }
    }

    /**
     * Esegue un'operazione binaria (`+` / `-`) tra due [NumericValue] con la stessa
     * finalizzazione (`finalizeForOutput`) e precisione adattiva di `=` (Audit Incarico 013 Difetto 3).
     */
    fun evaluateBinaryOp(
        op: BinaryOp,
        left: NumericValue,
        right: NumericValue,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> {
        val budget = context.budget
        val maxAdaptive = budget.maxAdaptiveWorkingPrecision
        var currentW = context.workingPrecision
        var attemptCtx = context
        var retries = 0

        while (true) {
            val stepRes = when (op) {
                BinaryOp.ADD -> NumericArithmetic.add(left, right, attemptCtx)
                BinaryOp.SUB -> NumericArithmetic.subtract(left, right, attemptCtx)
                BinaryOp.MUL -> NumericArithmetic.multiply(left, right, attemptCtx)
                BinaryOp.DIV -> NumericArithmetic.divide(left, right, attemptCtx)
                BinaryOp.MOD -> NumericArithmetic.mod(left, right, attemptCtx)
                BinaryOp.POW -> NumericArithmetic.pow(left, right, attemptCtx)
            }
            when (stepRes) {
                is MathResult.Success -> {
                    val value = stepRes.value
                    if (value !is ApproxDecimal) return stepRes
                    when (val finalized = value.finalizeForOutput(budget)) {
                        is MathResult.Success -> return finalized
                        is MathResult.Failure -> {
                            val err = finalized.error
                            val canRetry = err is MathError.NumericalError &&
                                err.kind == io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind.PRECISION_LIMIT &&
                                currentW < maxAdaptive &&
                                retries < MAX_ADAPTIVE_RETRIES
                            if (canRetry) {
                                val nextW = chooseNextWorkingPrecision(currentW, attemptCtx.suggestedWorkingPrecision, maxAdaptive)
                                if (nextW > currentW) {
                                    retries++
                                    currentW = nextW
                                    attemptCtx = attemptCtx.withWorkingPrecision(currentW, null)
                                    continue
                                }
                            }
                            return finalized
                        }
                    }
                }

                is MathResult.Failure -> {
                    val err = stepRes.error
                    val canRetry = err is MathError.NumericalError &&
                        err.kind == io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind.PRECISION_LIMIT &&
                        currentW < maxAdaptive &&
                        retries < MAX_ADAPTIVE_RETRIES
                    if (canRetry) {
                        val nextW = chooseNextWorkingPrecision(currentW, attemptCtx.suggestedWorkingPrecision, maxAdaptive)
                        if (nextW > currentW) {
                            retries++
                            currentW = nextW
                            attemptCtx = attemptCtx.withWorkingPrecision(currentW, null)
                            continue
                        }
                    }
                    return stepRes
                }
            }
        }
    }

    private fun chooseNextWorkingPrecision(
        currentW: Int,
        suggestedW: Int,
        maxAdaptive: Int,
    ): Int {
        if (suggestedW > currentW) {
            return suggestedW.coerceAtMost(maxAdaptive)
        }
        return maxOf(currentW * 2, currentW + 128).coerceAtMost(maxAdaptive)
    }

    private fun evaluateSinglePass(
        node: SyntaxNode,
        env: EvaluationEnvironment,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val trace = context.trace
        val frames = ArrayDeque<Frame>()
        val values = ArrayDeque<NumericValue>()
        frames.addLast(Frame(node, expanded = false))

        while (frames.isNotEmpty()) {
            context.checkpoint()?.let { err ->
                if (trace != null && err !is MathError.Cancelled) {
                    recordErrorStep(trace, node, err)
                }
                return MathResult.Failure(err)
            }

            val frame = frames.removeLast()
            val current = frame.node

            if (!frame.expanded) {
                when (current) {
                    is SyntaxNode.NumberLiteral -> {
                        val v = current.value
                        checkExactLimits(v, context.budget)?.let { failure ->
                            if (trace != null) recordErrorStep(trace, current, failure.error)
                            return failure
                        }
                        values.addLast(v)
                    }

                    is SyntaxNode.PiConstant -> {
                        when (val piRes = ScientificFunctions.pi(context)) {
                            is MathResult.Success -> {
                                values.addLast(piRes.value)
                                if (trace != null) {
                                    recordValueStep(
                                        trace = trace,
                                        category = StepCategory.CONSTANT,
                                        node = current,
                                        value = piRes.value,
                                        description = "Costante irrazionale π (approssimazione decimale)",
                                        essential = false,
                                        budget = context.budget,
                                    )
                                }
                            }
                            is MathResult.Failure -> {
                                if (trace != null && piRes.error !is MathError.Cancelled) {
                                    recordErrorStep(trace, current, piRes.error)
                                }
                                return piRes
                            }
                        }
                    }

                    is SyntaxNode.Identifier -> {
                        when (current.kind) {
                            NameKind.CONSTANT -> {
                                when (current.name) {
                                    "e" -> when (val eRes = ScientificFunctions.e(context)) {
                                        is MathResult.Success -> {
                                            values.addLast(eRes.value)
                                            if (trace != null) {
                                                recordValueStep(
                                                    trace = trace,
                                                    category = StepCategory.CONSTANT,
                                                    node = current,
                                                    value = eRes.value,
                                                    description = "Costante irrazionale e (approssimazione decimale)",
                                                    essential = false,
                                                    budget = context.budget,
                                                )
                                            }
                                        }
                                        is MathResult.Failure -> {
                                            if (trace != null && eRes.error !is MathError.Cancelled) {
                                                recordErrorStep(trace, current, eRes.error)
                                            }
                                            return eRes
                                        }
                                    }

                                    "phi" -> when (val phiRes = ScientificFunctions.phi(context)) {
                                        is MathResult.Success -> {
                                            values.addLast(phiRes.value)
                                            if (trace != null) {
                                                recordValueStep(
                                                    trace = trace,
                                                    category = StepCategory.CONSTANT,
                                                    node = current,
                                                    value = phiRes.value,
                                                    description = "Sezione aurea φ = (1 + √5)/2 (approssimazione decimale)",
                                                    essential = false,
                                                    budget = context.budget,
                                                )
                                            }
                                        }
                                        is MathResult.Failure -> {
                                            if (trace != null && phiRes.error !is MathError.Cancelled) {
                                                recordErrorStep(trace, current, phiRes.error)
                                            }
                                            return phiRes
                                        }
                                    }

                                    else -> {
                                        val err = MathError.UnsupportedOperation(UnsupportedFeature.CONSTANT, current.name)
                                        if (trace != null) recordErrorStep(trace, current, err)
                                        return MathResult.Failure(err)
                                    }
                                }
                            }

                            NameKind.SESSION_NAME -> {
                                val resolved = when (current.name) {
                                    "Ans" -> env.ans
                                    "M" -> env.memory
                                    else -> null
                                }
                                if (resolved != null) {
                                    values.addLast(resolved)
                                    if (trace != null) {
                                        val label = if (current.name == "Ans") {
                                            "Sostituzione risultato precedente (Ans)"
                                        } else {
                                            "Sostituzione valore in memoria (M)"
                                        }
                                        recordValueStep(
                                            trace = trace,
                                            category = StepCategory.CONSTANT,
                                            node = current,
                                            value = resolved,
                                            description = label,
                                            essential = true,
                                            budget = context.budget,
                                        )
                                    }
                                } else {
                                    val err = MathError.UnsupportedOperation(UnsupportedFeature.SESSION_NAME, current.name)
                                    if (trace != null) recordErrorStep(trace, current, err)
                                    return MathResult.Failure(err)
                                }
                            }

                            NameKind.UNKNOWN, NameKind.KEYWORD -> {
                                val err = MathError.UnknownSymbol(current.name)
                                if (trace != null) recordErrorStep(trace, current, err)
                                return MathResult.Failure(err)
                            }

                            NameKind.FUNCTION -> {
                                val err = MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, current.name)
                                if (trace != null) recordErrorStep(trace, current, err)
                                return MathResult.Failure(err)
                            }
                        }
                    }

                    is SyntaxNode.Unary -> {
                        frame.expanded = true
                        frames.addLast(frame)
                        frames.addLast(Frame(current.operand, expanded = false))
                    }

                    is SyntaxNode.Factorial -> {
                        frame.expanded = true
                        frames.addLast(frame)
                        frames.addLast(Frame(current.operand, expanded = false))
                    }

                    is SyntaxNode.Binary -> {
                        // Identità pitagorica rigorosa: sin(x)^2 + cos(x)^2 = 1 (e ordine inverso).
                        // L'argomento x viene sempre valutato e verificato rispetto ai limiti
                        // trigonometrici prima di restituire ExactInteger(1).
                        val pythMatch = if (current.op == BinaryOp.ADD) {
                            matchPythagoreanTrigSum(current.left, current.right)
                        } else {
                            null
                        }
                        if (pythMatch != null) {
                            val (firstFn, sharedArg) = pythMatch
                            frames.addLast(
                                Frame(
                                    node = current,
                                    expanded = true,
                                    kind = FrameKind.PYTHAGOREAN_TRIG,
                                    trigFn = firstFn,
                                ),
                            )
                            frames.addLast(Frame(sharedArg, expanded = false))
                            continue
                        }

                        // Identità algebrica rigorosa: E - E = 0 quando i due operandi AST sono
                        // strutturalmente identici. L'operando viene sempre valutato prima per
                        // verificare eventuali errori di dominio, limiti o simboli sconosciuti.
                        if (current.op == BinaryOp.SUB && current.left == current.right) {
                            frames.addLast(
                                Frame(
                                    node = current,
                                    expanded = true,
                                    kind = FrameKind.IDENTICAL_SUB,
                                ),
                            )
                            frames.addLast(Frame(current.left, expanded = false))
                            continue
                        }

                        frame.expanded = true
                        frames.addLast(frame)
                        frames.addLast(Frame(current.right, expanded = false))
                        frames.addLast(Frame(current.left, expanded = false))
                    }

                    is SyntaxNode.FunctionCall -> {
                        val expected = expectedArity(current.name)
                        if (current.arguments.size != expected) {
                            val err = MathError.DomainError(DomainErrorKind.INVALID_ARITY)
                            if (trace != null) recordErrorStep(trace, current, err)
                            return MathResult.Failure(err)
                        }
                        if (expected == 2) {
                            frame.expanded = true
                            frames.addLast(frame)
                            frames.addLast(Frame(current.arguments[1], expanded = false))
                            frames.addLast(Frame(current.arguments[0], expanded = false))
                            continue
                        }
                        val argNode = current.arguments[0]

                        // Casi esatti strutturali B2 / Incarico 008 (senza CAS):
                        // 1. ln(e) = 1
                        if (current.name == "ln" && isEulerConstantNode(argNode)) {
                            values.addLast(ExactInteger.ONE)
                            if (trace != null) {
                                recordValueStep(
                                    trace = trace,
                                    category = StepCategory.EXACT_SPECIAL,
                                    node = current,
                                    value = ExactInteger.ONE,
                                    description = "Caso esatto: ln(e) = 1",
                                    essential = true,
                                    budget = context.budget,
                                )
                            }
                            continue
                        }
                        // 2. ln(e^x) = x e ln(exp(x)) = x: valuta sempre x prima di restituirlo
                        if (current.name == "ln") {
                            val expArg = extractEulerExponent(argNode)
                            if (expArg != null) {
                                frames.addLast(
                                    Frame(
                                        node = current,
                                        expanded = true,
                                        kind = FrameKind.LN_OF_EXP,
                                    ),
                                )
                                frames.addLast(Frame(expArg, expanded = false))
                                continue
                            }
                        }
                        // 3. sin/cos/tan di un multiplo razionale esplicito di π in modalità radianti
                        if (env.angleUnit == AngleUnit.RADIANS &&
                            (current.name == "sin" || current.name == "cos" || current.name == "tan")
                        ) {
                            val piFactor = extractRationalMultipleOfPi(argNode, context)
                            if (piFactor != null) {
                                val exactTrig = ScientificFunctions.exactTrigOfRationalMultipleOfPi(
                                    fn = current.name,
                                    k = piFactor,
                                    context = context,
                                )
                                if (exactTrig != null) {
                                    when (exactTrig) {
                                        is MathResult.Success -> {
                                            values.addLast(exactTrig.value)
                                            if (trace != null) {
                                                recordValueStep(
                                                    trace = trace,
                                                    category = StepCategory.EXACT_SPECIAL,
                                                    node = current,
                                                    value = exactTrig.value,
                                                    description = "Valore trigonometrico esatto per multiplo razionale di π",
                                                    essential = true,
                                                    budget = context.budget,
                                                )
                                            }
                                            continue
                                        }
                                        is MathResult.Failure -> {
                                            if (trace != null && exactTrig.error !is MathError.Cancelled) {
                                                recordErrorStep(trace, current, exactTrig.error)
                                            }
                                            return exactTrig
                                        }
                                    }
                                }
                            }
                        }

                        frame.expanded = true
                        frames.addLast(frame)
                        frames.addLast(Frame(argNode, expanded = false))
                    }
                }
            } else {
                val stepResult: MathResult<NumericValue> = when (frame.kind) {
                    FrameKind.LN_OF_EXP -> {
                        val exponentValue = values.removeLast()
                        MathResult.Success(exponentValue)
                    }

                    FrameKind.PYTHAGOREAN_TRIG -> {
                        val argValue = values.removeLast()
                        val rangeErr = ScientificFunctions.checkTrigRange(
                            fn = frame.trigFn ?: "sin",
                            x = argValue,
                            unit = env.angleUnit,
                            context = context,
                        )
                        if (rangeErr != null) {
                            MathResult.Failure(rangeErr)
                        } else {
                            MathResult.Success(ExactInteger.ONE)
                        }
                    }

                    FrameKind.IDENTICAL_SUB -> {
                        // L'operando è già stato valutato e validato; scartiamo il valore e restituiamo 0 esatto.
                        values.removeLast()
                        MathResult.Success(ExactInteger.ZERO)
                    }

                    FrameKind.NORMAL -> when (current) {
                        is SyntaxNode.Unary -> {
                            val operand = values.removeLast()
                            when (current.op) {
                                UnaryOp.POS -> MathResult.Success(operand)
                                UnaryOp.NEG -> NumericArithmetic.negate(operand, context)
                            }
                        }

                        is SyntaxNode.Factorial -> {
                            val operand = values.removeLast()
                            NumericArithmetic.factorial(operand, context)
                        }

                        is SyntaxNode.Binary -> {
                            val right = values.removeLast()
                            val left = values.removeLast()
                            when (current.op) {
                                BinaryOp.ADD -> NumericArithmetic.add(left, right, context)
                                BinaryOp.SUB -> NumericArithmetic.subtract(left, right, context)
                                BinaryOp.MUL -> NumericArithmetic.multiply(left, right, context)
                                BinaryOp.DIV -> NumericArithmetic.divide(left, right, context)
                                BinaryOp.MOD -> NumericArithmetic.mod(left, right, context)
                                BinaryOp.POW -> NumericArithmetic.pow(left, right, context)
                            }
                        }

                        is SyntaxNode.FunctionCall -> {
                            if (expectedArity(current.name) == 2) {
                                val arg2 = values.removeLast()
                                val arg1 = values.removeLast()
                                evalBinaryFunction(current.name, arg1, arg2, context)
                            } else {
                                val arg = values.removeLast()
                                evalFunction(current.name, arg, env.angleUnit, context)
                            }
                        }

                        else -> error("Nodo non previsto in riduzione: $current")
                    }
                }

                when (stepResult) {
                    is MathResult.Success -> {
                        val outVal = stepResult.value
                        values.addLast(outVal)
                        if (trace != null) {
                            recordReducedStep(trace, frame, current, outVal, env, context.budget)
                        }
                    }

                    is MathResult.Failure -> {
                        if (trace != null && stepResult.error !is MathError.Cancelled) {
                            trace.consumeTrigReduction()
                            recordErrorStep(trace, current, stepResult.error)
                        }
                        return stepResult
                    }
                }
            }
        }

        return MathResult.Success(values.removeLast())
    }

    fun evaluate(
        input: String,
        env: EvaluationEnvironment = EvaluationEnvironment(),
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> = when (val parsed = ExpressionParser.parse(input, context)) {
        is MathResult.Failure -> {
            context.trace?.let { trace ->
                if (parsed.error !is MathError.Cancelled) {
                    trace.record(
                        category = StepCategory.ERROR,
                        expression = input,
                        resultText = "Errore di sintassi",
                        description = "Analisi sintattica interrotta",
                        essential = true,
                        error = parsed.error,
                    )
                }
            }
            parsed
        }

        is MathResult.Success -> evaluate(parsed.value, env, context)
    }

    fun evaluate(
        input: String,
        budget: ComputationBudget,
        env: EvaluationEnvironment = EvaluationEnvironment(),
    ): MathResult<NumericValue> = evaluate(input, env, ExecutionContext(budget))

    /**
     * Valuta [input] registrando il procedimento reale in un [EvaluationTrace] immutabile.
     * La valutazione normale ([evaluate] con `trace = null`) non passa da qui e non alloca step.
     */
    fun evaluateWithTrace(
        input: String,
        env: EvaluationEnvironment = EvaluationEnvironment(),
        budget: ComputationBudget = ComputationBudget(),
        cancellation: CancellationToken = CancellationToken(),
    ): TracedEvaluation {
        val recorder = TraceRecorder(maxSteps = budget.maxTraceSteps)
        val context = ExecutionContext(budget = budget, cancellation = cancellation, trace = recorder)
        val result = evaluate(input, env, context)
        return TracedEvaluation(
            result = result,
            trace = recorder.build(expression = input),
        )
    }

    private fun recordReducedStep(
        trace: TraceRecorder,
        frame: Frame,
        node: SyntaxNode,
        value: NumericValue,
        env: EvaluationEnvironment,
        budget: ComputationBudget,
    ) {
        val trigInfo = trace.consumeTrigReduction()
        when (frame.kind) {
            FrameKind.LN_OF_EXP -> recordValueStep(
                trace = trace,
                category = StepCategory.IDENTITY,
                node = node,
                value = value,
                description = "Identità rigorosa ln(e^x) = x (argomento verificato)",
                essential = true,
                budget = budget,
            )

            FrameKind.PYTHAGOREAN_TRIG -> recordValueStep(
                trace = trace,
                category = StepCategory.IDENTITY,
                node = node,
                value = value,
                description = "Identità trigonometrica sin²(x) + cos²(x) = 1 (argomento verificato)",
                essential = true,
                budget = budget,
            )

            FrameKind.IDENTICAL_SUB -> recordValueStep(
                trace = trace,
                category = StepCategory.IDENTITY,
                node = node,
                value = value,
                description = "Identità algebrica x - x = 0 (operando verificato)",
                essential = true,
                budget = budget,
            )

            FrameKind.NORMAL -> when (node) {
                is SyntaxNode.Unary -> recordValueStep(
                    trace = trace,
                    category = StepCategory.ARITHMETIC,
                    node = node,
                    value = value,
                    description = if (node.op == UnaryOp.NEG) "Cambio di segno" else "Segno positivo",
                    essential = false,
                    budget = budget,
                )

                is SyntaxNode.Factorial -> recordValueStep(
                    trace = trace,
                    category = StepCategory.FACTORIAL,
                    node = node,
                    value = value,
                    description = "Calcolo esatto del fattoriale",
                    essential = true,
                    budget = budget,
                )

                is SyntaxNode.Binary -> {
                    val opDesc = when (node.op) {
                        BinaryOp.ADD -> if (value.isExact) "Addizione esatta" else "Addizione decimale (operando approssimato)"
                        BinaryOp.SUB -> if (value.isExact) "Sottrazione esatta" else "Sottrazione decimale (operando approssimato)"
                        BinaryOp.MUL -> if (value.isExact) "Moltiplicazione esatta" else "Moltiplicazione decimale (operando approssimato)"
                        BinaryOp.DIV -> if (value.isExact) "Divisione razionale esatta" else "Divisione decimale (operando approssimato)"
                        BinaryOp.MOD -> if (value.isExact) "Resto euclideo esatto" else "Resto euclideo approssimato"
                        BinaryOp.POW -> if (value.isExact) "Potenza esatta" else "Potenza approssimata"
                    }
                    recordValueStep(
                        trace = trace,
                        category = StepCategory.ARITHMETIC,
                        node = node,
                        value = value,
                        description = opDesc,
                        essential = false,
                        budget = budget,
                    )
                }

                is SyntaxNode.FunctionCall -> {
                    val isExact = value.isExact
                    val cat = if (isExact) StepCategory.EXACT_SPECIAL else StepCategory.FUNCTION
                    val desc = when (node.name) {
                        "sqrt" -> if (isExact) "Radice quadrata esatta" else "Radice quadrata irrazionale (Newton-Raphson)"
                        "cbrt" -> if (isExact) "Radice cubica esatta" else "Radice cubica irrazionale (Newton-Raphson)"
                        "sin", "cos", "tan" -> {
                            val unitTxt = if (env.angleUnit == AngleUnit.DEGREES) "gradi" else "radianti"
                            if (isExact) "Valore esatto di ${node.name} ($unitTxt)" else "Calcolo numerico di ${node.name} ($unitTxt)"
                        }
                        "asin", "acos", "atan" -> {
                            val unitTxt = if (env.angleUnit == AngleUnit.DEGREES) "gradi" else "radianti"
                            if (isExact) "Valore esatto di ${node.name} ($unitTxt)" else "Calcolo numerico di ${node.name} ($unitTxt)"
                        }
                        "ln" -> if (isExact) "Logaritmo naturale esatto" else "Logaritmo naturale approssimato"
                        "log" -> if (isExact) "Logaritmo decimale esatto" else "Logaritmo decimale approssimato"
                        "log2" -> if (isExact) "Logaritmo in base 2 esatto" else "Logaritmo in base 2 approssimato"
                        "exp" -> if (isExact) "Esponenziale esatto" else "Esponenziale approssimato"
                        "sinh", "cosh", "tanh" -> if (isExact) "Valore iperbolico esatto di ${node.name}" else "Calcolo numerico iperbolico ${node.name}"
                        "asinh", "acosh", "atanh" -> if (isExact) "Valore iperbolico inverso esatto di ${node.name}" else "Calcolo numerico iperbolico inverso ${node.name}"
                        "nCr", "comb" -> "Calcolo esatto delle combinazioni C(n, k)"
                        "nPr", "perm" -> "Calcolo esatto delle disposizioni P(n, k)"
                        "abs" -> if (isExact) "Valore assoluto esatto" else "Valore assoluto"
                        else -> "Valutazione ${node.name}"
                    }
                    recordValueStep(
                        trace = trace,
                        category = cat,
                        node = node,
                        value = value,
                        description = desc,
                        essential = true,
                        budget = budget,
                        trigReduction = trigInfo,
                    )
                }

                else -> Unit
            }
        }
    }

    private fun recordValueStep(
        trace: TraceRecorder,
        category: StepCategory,
        node: SyntaxNode,
        value: NumericValue,
        description: String,
        essential: Boolean,
        budget: ComputationBudget,
        trigReduction: io.github.otrynosys.calcolatrice.kernel.TrigReductionInfo? = null,
    ) {
        val formatted = when (value) {
            is ExactNumber -> ExactResultFormatter.format(value, DisplayMode.FRAZ) ?: value.toString()
            is ApproxDecimal -> ExactResultFormatter.format(value, DisplayMode.DEC) ?: value.toString()
        }
        val internalType = when (value) {
            is ExactInteger -> "ExactInteger"
            is ExactRational -> "ExactRational"
            is ApproxDecimal -> "ApproxDecimal"
        }
        val approx = value as? ApproxDecimal
        val actualWorkPrec = approx?.workingPrecision
        val actualGuard = actualWorkPrec?.let { (it - budget.decimalPrecision).coerceAtLeast(0) }
        trace.record(
            category = category,
            expression = ExpressionFormatter.format(node),
            resultText = formatted,
            description = description,
            essential = essential,
            exactness = value.provenance.exactness,
            approxReason = value.provenance.reasons.firstOrNull(),
            internalType = internalType,
            requestedPrecision = if (approx != null) budget.decimalPrecision else null,
            workingPrecision = actualWorkPrec,
            guardDigits = actualGuard,
            effectiveDigits = approx?.effectiveDigits,
            uncertaintyText = approx?.let { ApproxDecimal.formatUncertainty(it.absError) },
            roundingMode = if (approx != null) "HALF_EVEN (interno)" else null,
            trigReduction = trigReduction,
        )
    }

    private fun recordErrorStep(
        trace: TraceRecorder,
        node: SyntaxNode,
        error: MathError,
        description: String = error.javaClass.simpleName,
    ) {
        trace.record(
            category = StepCategory.ERROR,
            expression = ExpressionFormatter.format(node),
            resultText = "Errore",
            description = description,
            essential = true,
            error = error,
        )
    }

    private fun expectedArity(name: String): Int = when (name) {
        "nCr", "nPr", "comb", "perm" -> 2
        else -> 1
    }

    private fun evalBinaryFunction(
        name: String,
        arg1: NumericValue,
        arg2: NumericValue,
        context: ExecutionContext,
    ): MathResult<NumericValue> = when (name) {
        "nCr", "comb" -> ScientificFunctions.nCr(arg1, arg2, context)
        "nPr", "perm" -> ScientificFunctions.nPr(arg1, arg2, context)
        else -> MathResult.Failure(MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, name))
    }

    private fun evalFunction(
        name: String,
        arg: NumericValue,
        angleUnit: AngleUnit,
        context: ExecutionContext,
    ): MathResult<NumericValue> = when (name) {
        "abs" -> NumericArithmetic.abs(arg, context)
        "sqrt" -> ScientificFunctions.sqrt(arg, context)
        "cbrt" -> ScientificFunctions.cbrt(arg, context)
        "sin" -> ScientificFunctions.sin(arg, angleUnit, context)
        "cos" -> ScientificFunctions.cos(arg, angleUnit, context)
        "tan" -> ScientificFunctions.tan(arg, angleUnit, context)
        "asin" -> ScientificFunctions.asin(arg, angleUnit, context)
        "acos" -> ScientificFunctions.acos(arg, angleUnit, context)
        "atan" -> ScientificFunctions.atan(arg, angleUnit, context)
        "sinh" -> ScientificFunctions.sinh(arg, context)
        "cosh" -> ScientificFunctions.cosh(arg, context)
        "tanh" -> ScientificFunctions.tanh(arg, context)
        "asinh" -> ScientificFunctions.asinh(arg, context)
        "acosh" -> ScientificFunctions.acosh(arg, context)
        "atanh" -> ScientificFunctions.atanh(arg, context)
        "ln" -> ScientificFunctions.ln(arg, context)
        "log" -> ScientificFunctions.log10(arg, context)
        "log2" -> ScientificFunctions.log2(arg, context)
        "exp" -> ScientificFunctions.exp(arg, context)
        else -> MathResult.Failure(MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, name))
    }

    private fun isEulerConstantNode(node: SyntaxNode): Boolean =
        node is SyntaxNode.Identifier && node.kind == NameKind.CONSTANT && node.name == "e"

    /** Riconosce `e^x` oppure `exp(x)` per l'identità rigorosa `ln(e^x) = x`. */
    private fun extractEulerExponent(node: SyntaxNode): SyntaxNode? = when (node) {
        is SyntaxNode.Binary ->
            if (node.op == BinaryOp.POW && isEulerConstantNode(node.left)) node.right else null
        is SyntaxNode.FunctionCall ->
            if (node.name == "exp" && node.arguments.size == 1) node.arguments[0] else null
        else -> null
    }

    /**
     * Riconosce `sin(x)^2 + cos(x)^2` oppure `cos(x)^2 + sin(x)^2` (incluse le forme `sin^2(x)` /
     * `cos^2(x)` che producono lo stesso AST) quando i due argomenti AST sono identici.
     * Restituisce `(primaFunzione, argomentoCondiviso)`.
     */
    private fun matchPythagoreanTrigSum(
        left: SyntaxNode,
        right: SyntaxNode,
    ): Pair<String, SyntaxNode>? {
        val l = extractTrigSquared(left) ?: return null
        val r = extractTrigSquared(right) ?: return null
        val complementary = (l.first == "sin" && r.first == "cos") || (l.first == "cos" && r.first == "sin")
        if (!complementary) return null
        if (l.second != r.second) return null
        return Pair(l.first, l.second)
    }

    private fun extractTrigSquared(node: SyntaxNode): Pair<String, SyntaxNode>? {
        if (node !is SyntaxNode.Binary || node.op != BinaryOp.POW) return null
        val expNode = node.right
        if (expNode !is SyntaxNode.NumberLiteral) return null
        val expVal = expNode.value
        if (expVal !is ExactInteger || expVal.value != java.math.BigInteger.valueOf(2L)) return null
        val base = node.left
        if (base !is SyntaxNode.FunctionCall || base.arguments.size != 1) return null
        if (base.name != "sin" && base.name != "cos") return null
        return Pair(base.name, base.arguments[0])
    }

    /**
     * Riconosce strutturalmente un multiplo razionale esplicito di `π` (es. `π`, `2π`, `π/6`,
     * `-π/3`, `3π/4`, `(1/6)π`) per i casi esatti B2, restituendo il coefficiente razionale `k`.
     */
    private fun extractRationalMultipleOfPi(
        node: SyntaxNode,
        context: ExecutionContext,
        depth: Int = 0,
    ): ExactNumber? {
        if (depth > 8) return null
        return when (node) {
            is SyntaxNode.PiConstant -> ExactInteger.ONE

            is SyntaxNode.Unary -> {
                val inner = extractRationalMultipleOfPi(node.operand, context, depth + 1) ?: return null
                when (node.op) {
                    UnaryOp.POS -> inner
                    UnaryOp.NEG -> (ExactArithmetic.negate(inner, context) as? MathResult.Success)?.value
                }
            }

            is SyntaxNode.Binary -> when (node.op) {
                BinaryOp.MUL -> {
                    val leftNum = extractSimpleRational(node.left, context, depth + 1)
                    val rightPi = if (leftNum != null) extractRationalMultipleOfPi(node.right, context, depth + 1) else null
                    if (leftNum != null && rightPi != null) {
                        return (ExactArithmetic.multiply(leftNum, rightPi, context) as? MathResult.Success)?.value
                    }
                    val leftPi = extractRationalMultipleOfPi(node.left, context, depth + 1)
                    val rightNum = if (leftPi != null) extractSimpleRational(node.right, context, depth + 1) else null
                    if (leftPi != null && rightNum != null) {
                        return (ExactArithmetic.multiply(leftPi, rightNum, context) as? MathResult.Success)?.value
                    }
                    null
                }

                BinaryOp.DIV -> {
                    val leftPi = extractRationalMultipleOfPi(node.left, context, depth + 1) ?: return null
                    val rightNum = extractSimpleRational(node.right, context, depth + 1) ?: return null
                    if (rightNum.signum == 0) return null
                    (ExactArithmetic.divide(leftPi, rightNum, context) as? MathResult.Success)?.value
                }

                else -> null
            }

            else -> null
        }
    }

    private fun extractSimpleRational(
        node: SyntaxNode,
        context: ExecutionContext,
        depth: Int,
    ): ExactNumber? {
        if (depth > 8) return null
        return when (node) {
            is SyntaxNode.NumberLiteral -> node.value
            is SyntaxNode.Unary -> {
                val inner = extractSimpleRational(node.operand, context, depth + 1) ?: return null
                when (node.op) {
                    UnaryOp.POS -> inner
                    UnaryOp.NEG -> (ExactArithmetic.negate(inner, context) as? MathResult.Success)?.value
                }
            }
            is SyntaxNode.Binary -> if (node.op == BinaryOp.DIV) {
                val l = extractSimpleRational(node.left, context, depth + 1) ?: return null
                val r = extractSimpleRational(node.right, context, depth + 1) ?: return null
                if (r.signum == 0) return null
                (ExactArithmetic.divide(l, r, context) as? MathResult.Success)?.value
            } else {
                null
            }
            else -> null
        }
    }

    private fun checkExactLimits(value: ExactNumber, budget: ComputationBudget): MathResult.Failure? = when (value) {
        is ExactInteger -> if (value.magnitudeBits > budget.maxExactIntegerBits) {
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = budget.maxExactIntegerBits,
                    approximationAvailable = true,
                ),
            )
        } else {
            null
        }

        is ExactRational -> if (value.maxComponentBits > budget.maxExactRationalBits) {
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.RATIONAL_BITS,
                    limit = budget.maxExactRationalBits,
                    approximationAvailable = true,
                ),
            )
        } else {
            null
        }
    }
}
