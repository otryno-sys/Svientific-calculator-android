package io.github.otrynosys.calcolatrice.expression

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

/**
 * Valutatore esatto sull'AST con visita post-ordine interamente iterativa (v2.5 §6.2).
 *
 * Supporta esclusivamente:
 * - letterali numerici esatti ([ExactInteger], [ExactRational]);
 * - `+`, `-`, `*`, `/`, segno unario `+`/`-`, `mod` euclideo, `!`, `abs(x)` e potenze con esponente intero.
 *
 * Tutto ciò che esce dal perimetro dell'aritmetica esatta (radici, altre funzioni, costanti `π` e `e`,
 * esponenti non interi, `Ans` e `M`) produce un errore esplicito [MathError.UnsupportedOperation],
 * mai un'approssimazione.
 */
object ExactEvaluator {

    private class Frame(val node: SyntaxNode, var expanded: Boolean)

    fun evaluate(
        node: SyntaxNode,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        val frames = ArrayDeque<Frame>()
        val values = ArrayDeque<ExactNumber>()
        frames.addLast(Frame(node, expanded = false))

        while (frames.isNotEmpty()) {
            context.checkpoint()?.let { return MathResult.Failure(it) }

            val frame = frames.removeLast()
            val current = frame.node

            if (!frame.expanded) {
                when (current) {
                    is SyntaxNode.NumberLiteral -> {
                        val v = current.value
                        checkNumberLimits(v, context.budget)?.let { return it }
                        values.addLast(v)
                    }

                    is SyntaxNode.PiConstant -> {
                        return MathResult.Failure(
                            MathError.UnsupportedOperation(UnsupportedFeature.CONSTANT, "π"),
                        )
                    }

                    is SyntaxNode.Identifier -> {
                        return when (current.kind) {
                            NameKind.CONSTANT -> MathResult.Failure(
                                MathError.UnsupportedOperation(UnsupportedFeature.CONSTANT, current.name),
                            )
                            NameKind.SESSION_NAME -> MathResult.Failure(
                                MathError.UnsupportedOperation(UnsupportedFeature.SESSION_NAME, current.name),
                            )
                            NameKind.UNKNOWN -> MathResult.Failure(
                                MathError.UnknownSymbol(current.name),
                            )
                            NameKind.FUNCTION -> MathResult.Failure(
                                MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, current.name),
                            )
                            NameKind.KEYWORD -> MathResult.Failure(
                                MathError.UnknownSymbol(current.name),
                            )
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
                        frame.expanded = true
                        frames.addLast(frame)
                        // Ordine di valutazione sinistra -> destra: si spinge prima right, poi left.
                        frames.addLast(Frame(current.right, expanded = false))
                        frames.addLast(Frame(current.left, expanded = false))
                    }

                    is SyntaxNode.FunctionCall -> {
                        if (current.name != "abs") {
                            return MathResult.Failure(
                                MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, current.name),
                            )
                        }
                        if (current.arguments.size != 1) {
                            return MathResult.Failure(
                                MathError.DomainError(DomainErrorKind.INVALID_ARITY),
                            )
                        }
                        frame.expanded = true
                        frames.addLast(frame)
                        frames.addLast(Frame(current.arguments[0], expanded = false))
                    }
                }
            } else {
                val stepResult: MathResult<ExactNumber> = when (current) {
                    is SyntaxNode.Unary -> {
                        val operand = values.removeLast()
                        when (current.op) {
                            UnaryOp.POS -> {
                                checkNumberLimits(operand, context.budget) ?: MathResult.Success(operand)
                            }
                            UnaryOp.NEG -> ExactArithmetic.negate(operand, context)
                        }
                    }

                    is SyntaxNode.Factorial -> {
                        val operand = values.removeLast()
                        ExactArithmetic.factorial(operand, context)
                    }

                    is SyntaxNode.Binary -> {
                        val right = values.removeLast()
                        val left = values.removeLast()
                        when (current.op) {
                            BinaryOp.ADD -> ExactArithmetic.add(left, right, context)
                            BinaryOp.SUB -> ExactArithmetic.subtract(left, right, context)
                            BinaryOp.MUL -> ExactArithmetic.multiply(left, right, context)
                            BinaryOp.DIV -> ExactArithmetic.divide(left, right, context)
                            BinaryOp.MOD -> ExactArithmetic.mod(left, right, context)
                            BinaryOp.POW -> {
                                if (right !is ExactInteger) {
                                    MathResult.Failure(
                                        MathError.UnsupportedOperation(
                                            feature = UnsupportedFeature.NON_INTEGER_EXPONENT,
                                            detail = right.toString(),
                                        ),
                                    )
                                } else {
                                    ExactArithmetic.pow(left, right, context)
                                }
                            }
                        }
                    }

                    is SyntaxNode.FunctionCall -> {
                        val arg = values.removeLast()
                        ExactArithmetic.abs(arg, context)
                    }

                    else -> error("Nodo foglia non previsto in fase di riduzione: $current")
                }

                when (stepResult) {
                    is MathResult.Success -> values.addLast(stepResult.value)
                    is MathResult.Failure -> return stepResult
                }
            }
        }

        return MathResult.Success(values.removeLast())
    }

    fun evaluate(node: SyntaxNode, budget: ComputationBudget): MathResult<ExactNumber> =
        evaluate(node, ExecutionContext(budget))

    /** Pipeline completa: parsing + valutazione esatta con lo stesso [ExecutionContext]. */
    fun evaluate(
        input: String,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> = when (val parsed = ExpressionParser.parse(input, context)) {
        is MathResult.Failure -> parsed
        is MathResult.Success -> evaluate(parsed.value, context)
    }

    fun evaluate(input: String, budget: ComputationBudget): MathResult<ExactNumber> =
        evaluate(input, ExecutionContext(budget))

    private fun checkNumberLimits(value: ExactNumber, budget: ComputationBudget): MathResult.Failure? = when (value) {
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
