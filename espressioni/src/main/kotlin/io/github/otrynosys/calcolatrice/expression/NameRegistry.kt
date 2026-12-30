package io.github.otrynosys.calcolatrice.expression

/**
 * Registro statico dei nomi dell'MVP (v2.5 §5.1 e allegato decisioni B1, B3).
 *
 * La classificazione dipende solo dal nome del token, senza alcuna euristica sui valori.
 */
object NameRegistry {
    val functions: Set<String> = setOf(
        "abs",
        "sqrt",
        "cbrt",
        "sin",
        "cos",
        "tan",
        "asin",
        "acos",
        "atan",
        "ln",
        "log",
        "exp",
    )

    /** Funzioni che ammettono la potenza abbreviata `f^n x` / `f^n(x)` nell'MVP (D12 + B1). */
    val powerShorthandFunctions: Set<String> = setOf(
        "sin",
        "cos",
        "tan",
    )

    val constants: Set<String> = setOf("e")

    val keywords: Set<String> = setOf("mod")

    val sessionNames: Set<String> = setOf("Ans", "M")

    fun classify(name: String): NameKind = when (name) {
        in functions -> NameKind.FUNCTION
        in constants -> NameKind.CONSTANT
        in keywords -> NameKind.KEYWORD
        in sessionNames -> NameKind.SESSION_NAME
        else -> NameKind.UNKNOWN
    }

    fun supportsPowerShorthand(name: String): Boolean = name in powerShorthandFunctions
}
