package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.number.ExactRational

/**
 * Formatta un [SyntaxNode] in notazione matematica infissa leggibile in modo interamente
 * iterativo (senza ricorsione, coerente con v2.5 §6.2), rispettando precedenze, parentesi,
 * funzioni, frazioni, potenze, fattoriali e costanti.
 */
object ExpressionFormatter {

    const val DEFAULT_MAX_CHARS: Int = 500

    private class Task(
        val node: SyntaxNode,
        val parentPrecedence: Int,
        val needsParensOnEqual: Boolean,
    )

    fun format(node: SyntaxNode, maxChars: Int = DEFAULT_MAX_CHARS): String {
        require(maxChars > 0) { "maxChars deve essere positivo" }
        val sb = StringBuilder()
        val stack = ArrayDeque<Any>()
        stack.addLast(Task(node, parentPrecedence = 0, needsParensOnEqual = false))

        while (stack.isNotEmpty()) {
            when (val item = stack.removeLast()) {
                is String -> {
                    val remaining = maxChars - sb.length
                    if (item.length > remaining) {
                        if (remaining > 1) sb.append(item, 0, remaining - 1)
                        sb.append('…')
                        return sb.toString()
                    }
                    sb.append(item)
                }

                is Task -> pushNode(item, stack)
            }
        }
        return sb.toString()
    }

    private fun pushNode(task: Task, stack: ArrayDeque<Any>) {
        val node = task.node
        val nodePrec = precedenceOf(node)
        val wrap = nodePrec < task.parentPrecedence ||
            (nodePrec == task.parentPrecedence && task.needsParensOnEqual)

        if (wrap) stack.addLast(")")

        when (node) {
            is SyntaxNode.NumberLiteral -> {
                val v = node.value
                val text = if (v.isInteger) v.numerator.toString() else "${v.numerator}/${v.denominator}"
                stack.addLast(text)
            }

            is SyntaxNode.PiConstant -> stack.addLast("π")

            is SyntaxNode.Identifier -> stack.addLast(node.name)

            is SyntaxNode.Unary -> {
                val opStr = if (node.op == UnaryOp.NEG) "-" else "+"
                val operandNeedsParen = node.operand is SyntaxNode.Binary &&
                    (node.operand.op == BinaryOp.ADD || node.operand.op == BinaryOp.SUB || node.operand.op == BinaryOp.POW)
                if (operandNeedsParen) {
                    stack.addLast(")")
                    stack.addLast(Task(node.operand, parentPrecedence = 0, needsParensOnEqual = false))
                    stack.addLast("(")
                } else {
                    stack.addLast(Task(node.operand, parentPrecedence = 25, needsParensOnEqual = false))
                }
                stack.addLast(opStr)
            }

            is SyntaxNode.Factorial -> {
                stack.addLast("!")
                stack.addLast(Task(node.operand, parentPrecedence = 60, needsParensOnEqual = true))
            }

            is SyntaxNode.Binary -> {
                when (node.op) {
                    BinaryOp.ADD -> {
                        stack.addLast(Task(node.right, parentPrecedence = 10, needsParensOnEqual = false))
                        stack.addLast(" + ")
                        stack.addLast(Task(node.left, parentPrecedence = 10, needsParensOnEqual = false))
                    }

                    BinaryOp.SUB -> {
                        stack.addLast(Task(node.right, parentPrecedence = 10, needsParensOnEqual = true))
                        stack.addLast(" - ")
                        stack.addLast(Task(node.left, parentPrecedence = 10, needsParensOnEqual = false))
                    }

                    BinaryOp.MUL -> {
                        stack.addLast(Task(node.right, parentPrecedence = 20, needsParensOnEqual = false))
                        stack.addLast(" × ")
                        stack.addLast(Task(node.left, parentPrecedence = 20, needsParensOnEqual = false))
                    }

                    BinaryOp.DIV -> {
                        stack.addLast(Task(node.right, parentPrecedence = 20, needsParensOnEqual = true))
                        stack.addLast("/")
                        stack.addLast(Task(node.left, parentPrecedence = 20, needsParensOnEqual = false))
                    }

                    BinaryOp.MOD -> {
                        stack.addLast(Task(node.right, parentPrecedence = 20, needsParensOnEqual = true))
                        stack.addLast(" mod ")
                        stack.addLast(Task(node.left, parentPrecedence = 20, needsParensOnEqual = false))
                    }

                    BinaryOp.POW -> {
                        // Potenza associativa a destra: base con precedenza <= 50 (es. -2 o a^b o 1/2) va tra parentesi.
                        val rightNeedsParen = node.right is SyntaxNode.Unary ||
                            (node.right is SyntaxNode.Binary && node.right.op != BinaryOp.POW) ||
                            (node.right is SyntaxNode.NumberLiteral && node.right.value is ExactRational)
                        if (rightNeedsParen) {
                            stack.addLast(")")
                            stack.addLast(Task(node.right, parentPrecedence = 0, needsParensOnEqual = false))
                            stack.addLast("(")
                        } else {
                            stack.addLast(Task(node.right, parentPrecedence = 50, needsParensOnEqual = false))
                        }
                        stack.addLast("^")
                        stack.addLast(Task(node.left, parentPrecedence = 50, needsParensOnEqual = true))
                    }
                }
            }

            is SyntaxNode.FunctionCall -> {
                val fnLabel = if (node.name == "sqrt") "√" else node.name
                stack.addLast(")")
                for (i in node.arguments.lastIndex downTo 0) {
                    stack.addLast(Task(node.arguments[i], parentPrecedence = 0, needsParensOnEqual = false))
                    if (i > 0) stack.addLast(", ")
                }
                stack.addLast("$fnLabel(")
            }
        }

        if (wrap) stack.addLast("(")
    }

    private fun precedenceOf(node: SyntaxNode): Int = when (node) {
        is SyntaxNode.NumberLiteral -> if (node.value is ExactRational) 20 else 100
        is SyntaxNode.PiConstant, is SyntaxNode.Identifier, is SyntaxNode.FunctionCall -> 100
        is SyntaxNode.Factorial -> 60
        is SyntaxNode.Unary -> 25
        is SyntaxNode.Binary -> when (node.op) {
            BinaryOp.ADD, BinaryOp.SUB -> 10
            BinaryOp.MUL, BinaryOp.DIV, BinaryOp.MOD -> 20
            BinaryOp.POW -> 50
        }
    }
}
