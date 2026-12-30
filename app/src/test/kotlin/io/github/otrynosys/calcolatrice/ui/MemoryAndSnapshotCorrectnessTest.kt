package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.Provenance
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.ExactInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.concurrent.Executor

/**
 * Test per i Difetti 3 e 4 (Audit Incarico 013):
 * - Difetto 3: M+/M- devono usare la stessa finalizzazione e precisione adattiva di =;
 *   in caso di errore (es. PRECISION_LIMIT), M deve restare invariata.
 * - Difetto 4: il salvataggio/ripristino di Ans e M in CalculatorSessionSnapshot deve conservare
 *   absError, precision ed effectiveDigits.
 */
class MemoryAndSnapshotCorrectnessTest {

    private val directExecutor = Executor { it.run() }

    private fun newController(budget: ComputationBudget = ComputationBudget()): CalculatorController =
        CalculatorController(
            budget = budget,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

    @Test
    fun `difetto 3 - M+ e M- usano finalizzazione e precisione adattiva e lasciano M invariata su errore`() {
        val controller = newController()

        // 1. Calcola 10^50 e memorizza in M
        controller.replaceExpression("10^50")
        controller.evaluate()
        controller.memoryAdd()
        val mInitial = controller.state.memory
        assertTrue(mInitial is ExactInteger)

        // 2. Calcola sqrt(2) e somma a M (10^50 + sqrt(2) a 34 cifre -> 1E+50 finalizzato con absError ~ 5E+16)
        controller.replaceExpression("sqrt(2)")
        controller.evaluate()
        controller.memoryAdd()
        val mAfterAdd = controller.state.memory
        assertTrue(mAfterAdd is ApproxDecimal, "M dopo 10^50 + sqrt(2) deve essere ApproxDecimal")
        assertTrue((mAfterAdd as ApproxDecimal).effectiveDigits >= 34)

        // 3. Calcola 10^50 e sottrae da M -> cancellazione catastrofica (1E+50 - 10^50 = 0 con absError > 0):
        // DEVE fallire con errore esplicito e lasciare M INVARIATA a mAfterAdd!
        controller.replaceExpression("10^50")
        controller.evaluate()
        controller.memorySubtract()

        assertNotNull(controller.state.errorMessage, "M- con cancellazione catastrofica deve segnalare errore")
        assertEquals(
            mAfterAdd,
            controller.state.memory,
            "In caso di errore su M-, la memoria M deve restare invariata",
        )
    }

    @Test
    fun `difetto 4 - salvataggio e ripristino di Ans e M conservano absError, precision ed effectiveDigits`() {
        val budget100 = ComputationBudget(decimalPrecision = 100)
        val prov100 = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, 100)
        val customAns = (
            ApproxDecimal.ofWorking(
                raw = BigDecimal("1.4142135623730950488016887242096980785696718753769"),
                absError = BigDecimal("2.5E-45"),
                targetPrecision = 100,
                workingPrecision = 116,
                budget = budget100,
                provenance = prov100,
            ) as MathResult.Success
            ).value
        val customMem = (
            ApproxDecimal.ofWorking(
                raw = BigDecimal("3.1415926535897932384626433832795029"),
                absError = BigDecimal("7.5E-30"),
                targetPrecision = 34,
                workingPrecision = 50,
                budget = ComputationBudget(),
                provenance = Provenance.approximate(ApproxReason.APPROXIMATE_INPUT, 30),
            ) as MathResult.Success
            ).value

        val state = CalculatorUiState(
            expression = "Ans + M",
            ans = customAns,
            memory = customMem,
        )

        val snapshot = CalculatorSessionSnapshot.fromUiState(state)
        val restored = snapshot.toUiState()

        val restoredAns = restored.ans as? ApproxDecimal
        val restoredMem = restored.memory as? ApproxDecimal
        assertNotNull(restoredAns)
        assertNotNull(restoredMem)

        assertEquals(0, customAns.value.compareTo(restoredAns!!.value))
        assertEquals(0, customAns.absError.compareTo(restoredAns.absError), "Ans absError non conservato")
        assertEquals(customAns.precision, restoredAns.precision, "Ans precision non conservata")
        assertEquals(customAns.effectiveDigits, restoredAns.effectiveDigits, "Ans effectiveDigits non conservati")

        assertEquals(0, customMem.value.compareTo(restoredMem!!.value))
        assertEquals(0, customMem.absError.compareTo(restoredMem.absError), "M absError non conservato")
        assertEquals(customMem.precision, restoredMem.precision, "M precision non conservata")
        assertEquals(customMem.effectiveDigits, restoredMem.effectiveDigits, "M effectiveDigits non conservati")
    }
}
