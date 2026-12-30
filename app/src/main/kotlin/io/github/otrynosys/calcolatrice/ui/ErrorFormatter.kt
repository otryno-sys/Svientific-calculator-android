package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.kernel.BudgetResource
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.SyntaxErrorCode
import io.github.otrynosys.calcolatrice.kernel.UnsupportedFeature

/** Traduce gli errori tipizzati del motore in messaggi chiari in italiano. */
object ErrorFormatter {

    fun format(error: MathError): String? = when (error) {
        MathError.Cancelled -> null

        is MathError.DivisionByZero ->
            "Divisione per zero non consentita."

        is MathError.DomainError -> when (error.kind) {
            DomainErrorKind.NEGATIVE_FACTORIAL ->
                "Il fattoriale è definito solo per numeri interi non negativi."
            DomainErrorKind.NON_INTEGER_FACTORIAL ->
                "Il fattoriale richiede un numero intero."
            DomainErrorKind.INVALID_ARITY ->
                "Numero di argomenti non valido per la funzione."
            DomainErrorKind.NEGATIVE_EVEN_ROOT ->
                "Fuori dominio: radice di indice pari di un numero negativo."
            DomainErrorKind.NON_POSITIVE_LOGARITHM ->
                "Fuori dominio: il logaritmo richiede un argomento strettamente positivo."
            DomainErrorKind.TRIG_OUT_OF_DOMAIN ->
                "Fuori dominio per la funzione trigonometrica."
            DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN ->
                "Fuori dominio per la funzione iperbolica."
            DomainErrorKind.INVALID_COMBINATORICS ->
                "Combinatoria definita solo per interi con 0 ≤ k ≤ n."
            DomainErrorKind.NEGATIVE_BASE_NON_INTEGER_EXPONENT ->
                "Fuori dominio: base negativa con esponente non intero."
        }

        is MathError.NumericalError -> when (error.kind) {
            NumericalErrorKind.OVERFLOW ->
                "Errore numerico: valore troppo grande (overflow)."
            NumericalErrorKind.UNDERFLOW ->
                "Errore numerico: valore troppo piccolo (underflow)."
            NumericalErrorKind.NON_CONVERGENCE ->
                "Errore numerico: calcolo non convergente."
            NumericalErrorKind.PRECISION_LIMIT ->
                "Errore numerico: precisione insufficiente per questo argomento."
        }

        is MathError.TrigArgumentRangeExceeded -> {
            val fnPart = error.functionName?.let { "Funzione «$it»: " } ?: ""
            val valPart = error.argumentValue?.let { "valore: $it, " } ?: ""
            "${fnPart}argomento trigonometrico fuori intervallo (${valPart}limite: ${error.limit})."
        }

        is MathError.UnknownSymbol ->
            "Simbolo sconosciuto: «${error.name}»."

        is MathError.UnsupportedOperation -> when (error.feature) {
            UnsupportedFeature.FUNCTION ->
                "Funzione non ancora supportata: «${error.detail ?: "?"}»."
            UnsupportedFeature.CONSTANT ->
                "Costante non ancora supportata: «${error.detail ?: "?"}»."
            UnsupportedFeature.NON_INTEGER_EXPONENT ->
                "Esponente non intero non ancora supportato."
            UnsupportedFeature.SESSION_NAME ->
                "Variabile di sessione non ancora supportata: «${error.detail ?: "?"}»."
        }

        is MathError.ExactLimitExceeded -> when (error.resource) {
            ExactResource.INTEGER_BITS ->
                "Numero intero troppo grande per il calcolo esatto (limite: ${error.limit} bit)."
            ExactResource.RATIONAL_BITS ->
                "Frazione troppo grande per il calcolo esatto (limite: ${error.limit} bit)."
        }

        is MathError.ExponentLimitExceeded ->
            "Esponente del numero troppo grande (limite: ${error.limit})."

        is MathError.NumberScaleExceeded ->
            "Troppe cifre decimali nel numero (limite: ${error.limit})."

        is MathError.AstHeightExceeded ->
            "Espressione troppo annidata o lunga (limite: ${error.limit})."

        is MathError.BudgetExceeded -> when (error.resource) {
            BudgetResource.INPUT_CHARS ->
                "Espressione troppo lunga (massimo ${error.limit} caratteri)."
            BudgetResource.TOKENS ->
                "Espressione troppo complessa (massimo ${error.limit} elementi)."
            BudgetResource.AST_NODES ->
                "Espressione troppo complessa (massimo ${error.limit} nodi)."
        }

        is MathError.TimeoutExceeded ->
            "Tempo di calcolo superato."

        is MathError.SyntaxError -> formatSyntax(error)
    }

    private fun formatSyntax(error: MathError.SyntaxError): String {
        val pos = error.position + 1
        return when (error.code) {
            SyntaxErrorCode.EmptyExpression ->
                "Inserisci un'espressione."
            SyntaxErrorCode.UnexpectedCharacter ->
                "Carattere non valido «${error.detail ?: "?"}» alla posizione $pos."
            SyntaxErrorCode.UnsupportedDelimiter ->
                "Delimitatore «${error.detail ?: "|"}» non supportato: usa abs(...)."
            SyntaxErrorCode.MalformedScientificLiteral ->
                "Notazione scientifica non valida alla posizione $pos."
            SyntaxErrorCode.NumberAfterOperand ->
                "Manca un operatore prima del numero alla posizione $pos."
            SyntaxErrorCode.ParenthesesRequiredInExponent ->
                "Aggiungi le parentesi nell'esponente (posizione $pos)."
            SyntaxErrorCode.AmbiguousInverseTrigNotation ->
                "Notazione ambigua alla posizione $pos."
            SyntaxErrorCode.UnsupportedFunctionPowerShorthand ->
                "Potenza abbreviata di funzione non supportata (posizione $pos)."
            SyntaxErrorCode.UnexpectedToken ->
                "Elemento imprevisto «${error.detail ?: "?"}» alla posizione $pos."
            SyntaxErrorCode.UnexpectedEndOfInput ->
                "Espressione incompleta."
            SyntaxErrorCode.MissingClosingParenthesis ->
                "Parentesi chiusa mancante (aperta alla posizione $pos)."
        }
    }
}
