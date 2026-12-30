package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.number.ExactNumber
import java.util.Collections

enum class UnaryOp { NEG, POS }

enum class BinaryOp { ADD, SUB, MUL, DIV, MOD, POW }

/**
 * Nodo immutabile dell'AST sintattico (v2.5 §6).
 *
 * Classi ordinarie (non `data class`): `height`, `size` e `hashCode` sono precalcolati in O(1)
 * dai figli; `equals`, `format` e `toString` sono implementati in modo interamente iterativo
 * con `kotlin.collections.ArrayDeque`.
 */
sealed class SyntaxNode private constructor(
    private val children: Array<SyntaxNode>,
    localHash: Int,
) {
    val height: Int
    val size: Int
    private val precomputedHash: Int

    init {
        var maxChildHeight = 0
        var totalSize = 1
        var h = localHash
        for (child in children) {
            if (child.height > maxChildHeight) maxChildHeight = child.height
            totalSize += child.size
            h = 31 * h + child.precomputedHash
        }
        height = 1 + maxChildHeight
        size = totalSize
        precomputedHash = h
    }

    val childCount: Int get() = children.size

    fun childAt(index: Int): SyntaxNode = children[index]

    internal abstract fun sameLocal(other: SyntaxNode): Boolean

    internal abstract fun pushFormatParts(stack: ArrayDeque<Any>)

    final override fun hashCode(): Int = precomputedHash

    final override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SyntaxNode) return false
        if (precomputedHash != other.precomputedHash ||
            height != other.height ||
            size != other.size
        ) {
            return false
        }

        val stack = ArrayDeque<SyntaxNode>()
        stack.addLast(this)
        stack.addLast(other)

        while (stack.isNotEmpty()) {
            val b = stack.removeLast()
            val a = stack.removeLast()
            if (a === b) continue
            if (a.precomputedHash != b.precomputedHash ||
                a.height != b.height ||
                a.size != b.size ||
                a.children.size != b.children.size ||
                !a.sameLocal(b)
            ) {
                return false
            }
            for (i in a.children.lastIndex downTo 0) {
                stack.addLast(a.children[i])
                stack.addLast(b.children[i])
            }
        }
        return true
    }

    /**
     * Formatta l'AST nella notazione della v2.5 §5.6 in modo iterativo.
     * Restituisce `null` se l'output supererebbe [maxChars].
     */
    fun format(maxChars: Int = DEFAULT_MAX_FORMAT_CHARS): String? {
        require(maxChars >= 0) { "maxChars non può essere negativo" }
        val sb = StringBuilder()
        val stack = ArrayDeque<Any>()
        stack.addLast(this)

        while (stack.isNotEmpty()) {
            when (val item = stack.removeLast()) {
                is String -> {
                    if (sb.length + item.length > maxChars) return null
                    sb.append(item)
                }
                is SyntaxNode -> item.pushFormatParts(stack)
            }
        }
        return sb.toString()
    }

    /** Rappresentazione iterativa troncata a [DEFAULT_MAX_FORMAT_CHARS] caratteri. */
    final override fun toString(): String {
        val sb = StringBuilder()
        val stack = ArrayDeque<Any>()
        stack.addLast(this)

        while (stack.isNotEmpty()) {
            when (val item = stack.removeLast()) {
                is String -> {
                    val remaining = DEFAULT_MAX_FORMAT_CHARS - sb.length
                    if (item.length > remaining) {
                        if (remaining > 0) sb.append(item, 0, remaining)
                        sb.append('…')
                        return sb.toString()
                    }
                    sb.append(item)
                }
                is SyntaxNode -> item.pushFormatParts(stack)
            }
        }
        return sb.toString()
    }

    class NumberLiteral(val value: ExactNumber) : SyntaxNode(
        children = EMPTY_CHILDREN,
        localHash = 31 * TAG_NUMBER + value.hashCode(),
    ) {
        override fun sameLocal(other: SyntaxNode): Boolean =
            other is NumberLiteral && value == other.value

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            val text = if (value.isInteger) {
                "Num ${value.numerator}"
            } else {
                "Num(${value.numerator}/${value.denominator})"
            }
            stack.addLast(text)
        }
    }

    class Identifier(
        val name: String,
        val kind: NameKind,
    ) : SyntaxNode(
        children = EMPTY_CHILDREN,
        localHash = 31 * (31 * TAG_IDENT + name.hashCode()) + kind.ordinal,
    ) {
        override fun sameLocal(other: SyntaxNode): Boolean =
            other is Identifier && name == other.name && kind == other.kind

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            stack.addLast("Id $name")
        }
    }

    object PiConstant : SyntaxNode(
        children = EMPTY_CHILDREN,
        localHash = TAG_PI,
    ) {
        override fun sameLocal(other: SyntaxNode): Boolean = other is PiConstant

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            stack.addLast("Pi")
        }
    }

    class Unary(
        val op: UnaryOp,
        val operand: SyntaxNode,
    ) : SyntaxNode(
        children = arrayOf(operand),
        localHash = 31 * TAG_UNARY + op.ordinal,
    ) {
        override fun sameLocal(other: SyntaxNode): Boolean =
            other is Unary && op == other.op

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            val prefix = when (op) {
                UnaryOp.NEG -> "Neg("
                UnaryOp.POS -> "Pos("
            }
            stack.addLast(")")
            stack.addLast(operand)
            stack.addLast(prefix)
        }
    }

    class Binary(
        val op: BinaryOp,
        val left: SyntaxNode,
        val right: SyntaxNode,
    ) : SyntaxNode(
        children = arrayOf(left, right),
        localHash = 31 * TAG_BINARY + op.ordinal,
    ) {
        override fun sameLocal(other: SyntaxNode): Boolean =
            other is Binary && op == other.op

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            val prefix = when (op) {
                BinaryOp.ADD -> "Add("
                BinaryOp.SUB -> "Sub("
                BinaryOp.MUL -> "Mul("
                BinaryOp.DIV -> "Div("
                BinaryOp.MOD -> "Mod("
                BinaryOp.POW -> "Pow("
            }
            stack.addLast(")")
            stack.addLast(right)
            stack.addLast(", ")
            stack.addLast(left)
            stack.addLast(prefix)
        }
    }

    class Factorial(val operand: SyntaxNode) : SyntaxNode(
        children = arrayOf(operand),
        localHash = TAG_FACT,
    ) {
        override fun sameLocal(other: SyntaxNode): Boolean = other is Factorial

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            stack.addLast(")")
            stack.addLast(operand)
            stack.addLast("Fact(")
        }
    }

    class FunctionCall private constructor(
        val name: String,
        private val argsArray: Array<SyntaxNode>,
    ) : SyntaxNode(
        children = argsArray,
        localHash = 31 * TAG_CALL + name.hashCode(),
    ) {
        constructor(name: String, arguments: List<SyntaxNode>) : this(name, arguments.toTypedArray())

        val arguments: List<SyntaxNode> = Collections.unmodifiableList(argsArray.asList())

        override fun sameLocal(other: SyntaxNode): Boolean =
            other is FunctionCall && name == other.name

        override fun pushFormatParts(stack: ArrayDeque<Any>) {
            stack.addLast("])")
            for (i in argsArray.lastIndex downTo 0) {
                stack.addLast(argsArray[i])
                if (i > 0) stack.addLast(", ")
            }
            stack.addLast("Call($name,[")
        }
    }

    companion object {
        const val DEFAULT_MAX_FORMAT_CHARS: Int = 10_000

        private val EMPTY_CHILDREN: Array<SyntaxNode> = emptyArray()

        private const val TAG_NUMBER = 1
        private const val TAG_IDENT = 2
        private const val TAG_PI = 3
        private const val TAG_UNARY = 4
        private const val TAG_BINARY = 5
        private const val TAG_FACT = 6
        private const val TAG_CALL = 7
    }
}
