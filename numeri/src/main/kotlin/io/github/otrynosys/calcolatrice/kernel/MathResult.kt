package io.github.otrynosys.calcolatrice.kernel

/**
 * Esito di un'operazione del motore: successo con valore oppure errore tipizzato.
 *
 * Nessuna eccezione non controllata deve uscire dai confini pubblici del motore (v2.5 §9.2).
 * La provenienza (`Provenance`) dei valori numerici verrà aggiunta con il valutatore.
 */
sealed class MathResult<out T> {
    data class Success<out T>(val value: T) : MathResult<T>()
    data class Failure(val error: MathError) : MathResult<Nothing>()
}
