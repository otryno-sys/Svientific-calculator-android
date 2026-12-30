package io.github.otrynosys.calcolatrice.scientific

import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MonotonicClock
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Test per il Difetto 5 (Audit Incarico 013):
 * `BigDecimalMath.lnDirect` deve rispettare il [CancellationToken] e la scadenza (`timeoutMillis`)
 * del chiamante invece di creare un [ExecutionContext] interno scollegato da 60 secondi.
 */
class LnDirectCancellationTest {

    @Test
    fun `difetto 5 - lnDirect rispetta CancellationToken del chiamante`() {
        val token = CancellationToken().apply { cancel() }
        val ctx = ExecutionContext(budget = ComputationBudget(), cancellation = token)
        val mc = MathContext(300, RoundingMode.HALF_EVEN)

        val result = BigDecimalMath.lnDirect(BigDecimal.valueOf(2L), mc, ctx)
        assertNull(result, "lnDirect deve restituire null quando il CancellationToken del chiamante è annullato")
    }

    @Test
    fun `difetto 5 - lnDirect rispetta la scadenza temporale del chiamante`() {
        var ticks = 0L
        val expiredClock = MonotonicClock {
            ticks++
            if (ticks <= 1L) 0L else 20_000_000_000L // 20s > timeoutMillis=10s
        }
        val ctx = ExecutionContext(
            budget = ComputationBudget(timeoutMillis = 10_000),
            clock = expiredClock,
        )
        val mc = MathContext(300, RoundingMode.HALF_EVEN)

        val result = BigDecimalMath.lnDirect(BigDecimal.valueOf(2L), mc, ctx)
        assertNull(result, "lnDirect deve restituire null quando il timeout del chiamante è scaduto")
    }
}
