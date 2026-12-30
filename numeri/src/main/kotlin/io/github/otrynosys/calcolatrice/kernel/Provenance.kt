package io.github.otrynosys.calcolatrice.kernel

/** Esattezza di un risultato numerico (v2.5 §7.2). */
enum class Exactness {
    EXACT,
    APPROXIMATE,
}

/** Motivo dell'approssimazione di un risultato (v2.5 §7.2). */
enum class ApproxReason {
    IRRATIONAL_RESULT,
    APPROXIMATE_INPUT,
    USER_REQUESTED,
}

/** Metadati di provenienza ed esattezza di un valore numerico (v2.5 §7.2). */
data class Provenance(
    val exactness: Exactness,
    val reasons: Set<ApproxReason> = emptySet(),
    val effectiveDigits: Int? = null,
) {
    companion object {
        val EXACT: Provenance = Provenance(Exactness.EXACT)

        fun approximate(reason: ApproxReason, digits: Int): Provenance =
            Provenance(Exactness.APPROXIMATE, setOf(reason), digits)

        fun combine(a: Provenance, b: Provenance, digits: Int): Provenance {
            if (a.exactness == Exactness.EXACT && b.exactness == Exactness.EXACT) return EXACT
            val reasons = LinkedHashSet<ApproxReason>()
            reasons.addAll(a.reasons)
            reasons.addAll(b.reasons)
            if (reasons.isEmpty()) reasons.add(ApproxReason.APPROXIMATE_INPUT)
            return Provenance(Exactness.APPROXIMATE, reasons, digits)
        }
    }
}
