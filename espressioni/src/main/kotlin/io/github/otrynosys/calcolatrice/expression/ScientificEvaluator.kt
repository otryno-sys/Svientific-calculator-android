package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.UnsupportedFeature
import io.github.otrynosys.calcolatrice.number.ExactArithmetic
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactRational
import io.github.otrynosys.calcolatrice.number.NumericArithmetic
import io.github.otrynosys.calcolatrice.number.NumericValue
import io.github.otrynosys.calcolatrice.scientific.ScientificFunctions

/** Ambiente di valutazione (unità angolare e variabili di sessione opzionali). */
data class EvaluationEnvironment(
    val angleUnit: AngleUnit = AngleUnit.RADIANS,
    val ans: NumericValue? = null,
    val memory: NumericValue? = null,
)

/**
 * Valutatore scientifico completo sull'AST con visita post-ordine interamente iterativa
 * (v2.5 §6.2, §7 e allegato decisioni B1–B2).
 *
 * - Conserva i risultati razionali esatti ([ExactInteger], [ExactRational]) ogni volta che il
 *   risultato è matematicamente esatto (tabella §7.4 e casi esatti B2: `ln(e) = 1`, `sin`/`cos`/`tan`
 *   di multipli razionali espliciti di `π`, radici perfette, potenze razionali perfette).
 * - Usa [io.github.otrynosys.calcolatrice.number.ApproxDecimal] (34 cifre predefinite, max 100)
 *   con `Provenance` esplicita per i risultati irrazionali o con operandi approssimati.
 * - Nessuna libreria matematica esterna a runtime; compatibile Android API 24.
 */
object ScientificEvaluator {

    private enum class FrameKind { NORMAL, LN_OF_EXP, PYTHAGOREAN_TRIG }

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
        val frames = ArrayDeque<Frame>()
        val values = ArrayDeque<NumericValue>()
        frames.addLast(Frame(node, expanded = false))

        while (frames.isNotEmpty()) {
            context.checkpoint()?.let { return MathResult.Failure(it) }

            val frame = frames.removeLast()
            val current = frame.node

            if (!frame.expanded) {
                when (current) {
                    is SyntaxNode.NumberLiteral -> {
                        val v = current.value
                        checkExactLimits(v, context.budget)?.let { return it }
                        values.addLast(v)
                    }

                    is SyntaxNode.PiConstant -> {
                        when (val piRes = ScientificFunctions.pi(context)) {
                            is MathResult.Success -> values.addLast(piRes.value)
                            is MathResult.Failure -> return piRes
                        }
                    }

                    is SyntaxNode.Identifier -> {
                        when (current.kind) {
                            NameKind.CONSTANT -> {
                                if (current.name == "e") {
                                    when (val eRes = ScientificFunctions.e(context)) {
                                        is MathResult.Success -> values.addLast(eRes.value)
                                        is MathResult.Failure -> return eRes
                                    }
                                } else {
                                    return MathResult.Failure(
                                        MathError.UnsupportedOperation(UnsupportedFeature.CONSTANT, current.name),
                                    )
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
                                } else {
                                    return MathResult.Failure(
                                        MathError.UnsupportedOperation(UnsupportedFeature.SESSION_NAME, current.name),
                                    )
                                }
                            }

                            NameKind.UNKNOWN, NameKind.KEYWORD -> {
                                return MathResult.Failure(MathError.UnknownSymbol(current.name))
                            }

                            NameKind.FUNCTION -> {
                                return MathResult.Failure(
                                    MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, current.name),
                                )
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

                        frame.expanded = true
                        frames.addLast(frame)
                        frames.addLast(Frame(current.right, expanded = false))
                        frames.addLast(Frame(current.left, expanded = false))
                    }

                    is SyntaxNode.FunctionCall -> {
                        if (current.arguments.size != 1) {
                            return MathResult.Failure(MathError.DomainError(DomainErrorKind.INVALID_ARITY))
                        }
                        val argNode = current.arguments[0]

                        // Casi esatti strutturali B2 / Incarico 008 (senza CAS):
                        // 1. ln(e) = 1
                        if (current.name == "ln" && isEulerConstantNode(argNode)) {
                            values.addLast(ExactInteger.ONE)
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
                                            continue
                                        }
                                        is MathResult.Failure -> return exactTrig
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
                            val arg = values.removeLast()
                            evalFunction(current.name, arg, env.angleUnit, context)
                        }

                        else -> error("Nodo non previsto in riduzione: $current")
                    }
                }

                when (stepResult) {
                    is MathResult.Success -> values.addLast(stepResult.value)
                    is MathResult.Failure -> return stepResult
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
        is MathResult.Failure -> parsed
        is MathResult.Success -> evaluate(parsed.value, env, context)
    }

    fun evaluate(
        input: String,
        budget: ComputationBudget,
        env: EvaluationEnvironment = EvaluationEnvironment(),
    ): MathResult<NumericValue> = evaluate(input, env, ExecutionContext(budget))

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
        "ln" -> ScientificFunctions.ln(arg, context)
        "log" -> ScientificFunctions.log10(arg, context)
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
