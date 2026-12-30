package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.kernel.EvaluationStep
import io.github.otrynosys.calcolatrice.kernel.EvaluationTrace
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.StepCategory
import io.github.otrynosys.calcolatrice.kernel.TraceLevel

/**
 * Formatta un [EvaluationTrace] in testo semplice, ordinato e leggibile per la copia
 * negli appunti (Incarico 012 Fase B).
 *
 * Riporta esclusivamente i passaggi e i metadati realmente registrati dal motore:
 * non ricostruisce passaggi mancanti e non inventa spiegazioni.
 */
object ProcedureFormatter {

    fun levelLabel(level: TraceLevel): String = when (level) {
        TraceLevel.ESSENTIAL -> "Essenziale"
        TraceLevel.COMPLETE -> "Completo"
        TraceLevel.TECHNICAL -> "Tecnico"
    }

    fun formatPlainText(
        trace: EvaluationTrace,
        level: TraceLevel,
        finalResult: String,
        errorMessage: String? = null,
    ): String = buildString {
        appendLine("Espressione: ${normalizeDisplayExpression(trace.expression)}")
        if (errorMessage != null) {
            appendLine("Esito: Errore — $errorMessage")
        } else if (finalResult.isNotEmpty()) {
            appendLine("Risultato: $finalResult")
        }
        appendLine("Livello: ${levelLabel(level)}")
        if (level == TraceLevel.TECHNICAL && trace.finalWorkingPrecision != null) {
            val req = trace.requestedPrecision
            val wp = trace.finalWorkingPrecision
            val retrySuffix = if (trace.adaptiveRetries > 0) {
                " · Retry adattivi: ${trace.adaptiveRetries}"
            } else {
                ""
            }
            if (req != null) {
                appendLine("Precisione esecuzione: richiesta $req cifre · lavoro effettiva $wp cifre$retrySuffix")
            } else {
                appendLine("Precisione esecuzione: lavoro effettiva $wp cifre$retrySuffix")
            }
        }
        if (trace.truncated) {
            appendLine("Avviso: traccia troncata al limite di ${trace.maxSteps} passaggi.")
        }
        appendLine()
        appendLine("Passaggi:")
        val visibleSteps = trace.stepsFor(level)
        if (visibleSteps.isEmpty()) {
            append("Nessun passaggio intermedio registrato.")
            return@buildString
        }
        for ((i, step) in visibleSteps.withIndex()) {
            appendStep(step, level)
            if (i < visibleSteps.lastIndex) appendLine()
        }
    }

    private fun StringBuilder.appendStep(step: EvaluationStep, level: TraceLevel) {
        if (step.category == StepCategory.ERROR) {
            val formattedErr = step.error?.let { ErrorFormatter.format(it) } ?: step.description
            append("${step.index}. ${step.expression} -> Errore: $formattedErr")
            if (level == TraceLevel.TECHNICAL && step.description.isNotBlank()) {
                appendLine()
                append("   Dettaglio: ${step.description}")
            }
            return
        }
        val badge = when (step.exactness) {
            Exactness.EXACT -> "Esatto"
            Exactness.APPROXIMATE -> "Approssimato"
            null -> null
        }
        append("${step.index}. ${step.expression} = ${step.resultText}")
        if (badge != null) {
            append(" [$badge]")
        }
        if (step.description.isNotBlank()) {
            append(" — ${step.description}")
        }
        if (level == TraceLevel.TECHNICAL) {
            val techLine = formatTechnicalMetadata(step)
            if (techLine != null) {
                appendLine()
                append("   $techLine")
            }
        }
    }

    /** Restituisce la riga di metadati tecnici realmente presenti sullo step, o `null` se assenti. */
    fun formatTechnicalMetadata(step: EvaluationStep): String? {
        val parts = buildList {
            step.internalType?.let { add("Tipo: $it") }
            step.exactness?.let { add("Provenance: $it") }
            step.approxReason?.let { add("Motivo: $it") }
            step.requestedPrecision?.let { req -> add("Richiesta: $req") }
            step.workingPrecision?.let { wp ->
                val g = step.guardDigits
                add(if (g != null) "Precisione: $wp (guardia $g)" else "Precisione: $wp")
            }
            step.effectiveDigits?.let { eff -> add("Affidabili: $eff") }
            step.uncertaintyText?.let { unc -> add("Incertezza: $unc") }
            step.roundingMode?.let { add("Arrot.: $it") }
            step.trigReduction?.let { tr ->
                add("Riduzione trig: π=${tr.piDigits} cifre, q=${tr.quotientDigits} cifre, r=${tr.reducedArgument}, affidabili=${tr.remainingReliableDigits}")
            }
        }
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }
}
