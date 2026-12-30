package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.Provenance
import io.github.otrynosys.calcolatrice.scientific.ScientificFunctions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * INCARICO 016 — Verifica diretta della conservazione delle cifre nelle somme interne del motore
 * numerico (`NumericArithmetic`, `ApproxDecimal`, `ExactResultFormatter`) a `workingPrecision = 4958`.
 *
 * Distingue esplicitamente:
 * - A. Conservazione numerica (presenza effettiva nel `BigDecimal` interno);
 * - B. Affidabilità numerica (distinguibilità rispetto a `absError` / `effectiveDigits`);
 * - C. Visualizzazione (formattazione a 10 cifre significative in `ExactResultFormatter`).
 */
class InternalDigitPreservationTest {

    private val budget = ComputationBudget(decimalPrecision = 34)
    private val workPrec = 4_958

    private fun newCtx(): ExecutionContext = ExecutionContext(budget = budget, workingPrecision = workPrec)

    private fun makeApprox(
        raw: BigDecimal,
        absError: BigDecimal,
    ): ApproxDecimal {
        val prov = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, workPrec)
        val res = ApproxDecimal.ofWorking(
            raw = raw,
            absError = absError,
            targetPrecision = budget.decimalPrecision,
            workingPrecision = workPrec,
            budget = budget,
            provenance = prov,
        )
        return (res as MathResult.Success).value
    }

    @Test
    fun `TEST 1 - somma a 101 cifre conserva esattamente B nel BigDecimal interno ma il formatter a 10 cifre lo nasconde`() {
        val ctx = newCtx()
        val valA = BigDecimal("3.202620093E-58")
        val valB = BigDecimal("-3.072757083E-158")
        val a = makeApprox(valA, BigDecimal("5.004E-58"))
        val b = makeApprox(valB, BigDecimal("5.004E-158"))

        val sumAB = (NumericArithmetic.add(a, b, ctx) as MathResult.Success).value as ApproxDecimal

        // A. Conservazione numerica: A + B != A nella rappresentazione BigDecimal completa
        assertNotEquals(0, sumAB.value.compareTo(a.value), "A + B deve differire da A nel BigDecimal interno")
        // Differenza esatta (senza arrotondamento) e via NumericArithmetic.subtract
        val exactDiff = sumAB.value.subtract(a.value)
        assertEquals(0, exactDiff.compareTo(valB), "Differenza BigDecimal esatta (A+B)-A deve essere esattamente B")

        val engineDiff = (NumericArithmetic.subtract(sumAB, a, ctx) as MathResult.Success).value as ApproxDecimal
        assertEquals(0, engineDiff.value.compareTo(valB), "NumericArithmetic.subtract(A+B, A) deve restituire esattamente B")

        // Verifica posizione decimale attesa: scala di sumAB copre fino a 10^-167 (10^-158 con 9 cifre frazionarie)
        assertEquals(167, sumAB.value.scale(), "Scala attesa 167 (contributo B alla posizione 10^-158..10^-167)")

        // C. Visualizzazione: il formatter a 10 cifre nasconde B senza alterare il valore interno
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(a, DisplayMode.DEC))
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(sumAB, DisplayMode.DEC))

        println("[TEST 1] A     = ${a.value}")
        println("[TEST 1] B     = ${b.value}")
        println("[TEST 1] A + B = ${sumAB.value}")
        println("[TEST 1] (A+B)-A (exact)  = $exactDiff")
        println("[TEST 1] (A+B)-A (engine) = ${engineDiff.value}")
    }

    @Test
    fun `TEST 2 - somme a 201 e 301 cifre conservano separatamente e cumulativamente B, C e D`() {
        val ctx = newCtx()
        val valA = BigDecimal("3.202620093E-58")
        val valB = BigDecimal("-3.072757083E-158")
        val valC = BigDecimal("-2.129616636E-258")
        val valD = BigDecimal("-2.007093287E-358")

        val a = makeApprox(valA, BigDecimal("5.004E-58"))
        val b = makeApprox(valB, BigDecimal("5.004E-158"))
        val c = makeApprox(valC, BigDecimal("5.004E-258"))
        val d = makeApprox(valD, BigDecimal("5.004E-358"))

        // Verifiche separate A + C (201 cifre) e A + D (301 cifre)
        val sumAC = (NumericArithmetic.add(a, c, ctx) as MathResult.Success).value as ApproxDecimal
        assertNotEquals(0, sumAC.value.compareTo(a.value))
        assertEquals(0, sumAC.value.subtract(a.value).compareTo(valC))
        assertEquals(0, ((NumericArithmetic.subtract(sumAC, a, ctx) as MathResult.Success).value as ApproxDecimal).value.compareTo(valC))

        val sumAD = (NumericArithmetic.add(a, d, ctx) as MathResult.Success).value as ApproxDecimal
        assertNotEquals(0, sumAD.value.compareTo(a.value))
        assertEquals(0, sumAD.value.subtract(a.value).compareTo(valD))
        assertEquals(0, ((NumericArithmetic.subtract(sumAD, a, ctx) as MathResult.Success).value as ApproxDecimal).value.compareTo(valD))

        // Catena cumulativa A + B + C + D
        val sumAB = (NumericArithmetic.add(a, b, ctx) as MathResult.Success).value as ApproxDecimal
        val sumABC = (NumericArithmetic.add(sumAB, c, ctx) as MathResult.Success).value as ApproxDecimal
        val sumABCD = (NumericArithmetic.add(sumABC, d, ctx) as MathResult.Success).value as ApproxDecimal

        assertEquals(0, sumAB.value.subtract(a.value).compareTo(valB))
        assertEquals(0, sumABC.value.subtract(sumAB.value).compareTo(valC))
        assertEquals(0, sumABCD.value.subtract(sumABC.value).compareTo(valD))
        assertEquals(367, sumABCD.value.scale(), "Scala attesa 367 (contributo D alla posizione 10^-358..10^-367)")

        // Visualizzazione a 10 cifre: identica per tutti i passi cumulativi
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(sumAB, DisplayMode.DEC))
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(sumABC, DisplayMode.DEC))
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(sumABCD, DisplayMode.DEC))

        println("[TEST 2] A+C - A = ${sumAC.value.subtract(a.value)} (atteso $valC)")
        println("[TEST 2] A+D - A = ${sumAD.value.subtract(a.value)} (atteso $valD)")
        println("[TEST 2] A+B+C+D = ${sumABCD.value}")
    }

    @Test
    fun `TEST 3 - motore reale NumericArithmetic e ScientificFunctions su MAX-004 a W=4958 prima di ogni formattazione`() {
        val ctx = newCtx()

        fun cancelBlock(fnVal: NumericValue, power10: Int): ApproxDecimal {
            val p10 = ExactInteger.of(java.math.BigInteger.TEN.pow(power10))
            val added = (NumericArithmetic.add(fnVal, p10, ctx) as MathResult.Success).value
            val subbed = (NumericArithmetic.subtract(added, p10, ctx) as MathResult.Success).value
            return (NumericArithmetic.subtract(subbed, fnVal, ctx) as MathResult.Success).value as ApproxDecimal
        }

        val sqrt2 = (ScientificFunctions.sqrt(ExactInteger.of(2), ctx) as MathResult.Success).value
        val ln2 = (ScientificFunctions.ln(ExactInteger.of(2), ctx) as MathResult.Success).value
        val cbrt3 = (ScientificFunctions.cbrt(ExactInteger.of(3), ctx) as MathResult.Success).value
        val exp1 = (ScientificFunctions.exp(ExactInteger.ONE, ctx) as MathResult.Success).value

        val r1 = cancelBlock(sqrt2, 4_900)
        val r2 = cancelBlock(ln2, 4_800)
        val r3 = cancelBlock(cbrt3, 4_700)
        val r4 = cancelBlock(exp1, 4_600)

        // Verifica che i 4 residui reali del motore abbiano gli ordini di grandezza distinti
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(r1, DisplayMode.DEC))
        assertEquals("≈-3.072757083E-158", ExactResultFormatter.format(r2, DisplayMode.DEC))
        assertEquals("≈-2.129616636E-258", ExactResultFormatter.format(r3, DisplayMode.DEC))
        assertEquals("≈-2.007093287E-358", ExactResultFormatter.format(r4, DisplayMode.DEC))

        // Somme cumulative tramite NumericArithmetic.add reale
        val s12 = (NumericArithmetic.add(r1, r2, ctx) as MathResult.Success).value as ApproxDecimal
        val s123 = (NumericArithmetic.add(s12, r3, ctx) as MathResult.Success).value as ApproxDecimal
        val s1234 = (NumericArithmetic.add(s123, r4, ctx) as MathResult.Success).value as ApproxDecimal

        // A. Conservazione numerica reale: ogni somma differisce dalla precedente esattamente per il
        // contributo aggiunto (a meno del mezzo ULP a 4958 cifre di S, cioè ~5E-5016)
        assertNotEquals(0, s12.value.compareTo(r1.value))
        assertNotEquals(0, s123.value.compareTo(s12.value))
        assertNotEquals(0, s1234.value.compareTo(s123.value))

        val d2 = s12.value.subtract(r1.value)
        val d3 = s123.value.subtract(s12.value)
        val d4 = s1234.value.subtract(s123.value)

        val errD2 = d2.subtract(r2.value).abs()
        val errD3 = d3.subtract(r3.value).abs()
        val errD4 = d4.subtract(r4.value).abs()

        assertTrue(errD2 <= ApproxDecimal.halfUlp(s12.value, workPrec), "Scarto su R2: $errD2")
        assertTrue(errD3 <= ApproxDecimal.halfUlp(s123.value, workPrec), "Scarto su R3: $errD3")
        assertTrue(errD4 <= ApproxDecimal.halfUlp(s1234.value, workPrec), "Scarto su R4: $errD4")

        // C. Visualizzazione a 10 cifre: tutte le somme cumulative mostrano 3.202620093E-58
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(s12, DisplayMode.DEC))
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(s123, DisplayMode.DEC))
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(s1234, DisplayMode.DEC))

        println("[TEST 3] R1 (10d)=${ExactResultFormatter.format(r1, DisplayMode.DEC)}, absErr=${r1.absError}, eff=${r1.effectiveDigits}")
        println("[TEST 3] R2 (10d)=${ExactResultFormatter.format(r2, DisplayMode.DEC)}, absErr=${r2.absError}, eff=${r2.effectiveDigits}")
        println("[TEST 3] R3 (10d)=${ExactResultFormatter.format(r3, DisplayMode.DEC)}, absErr=${r3.absError}, eff=${r3.effectiveDigits}")
        println("[TEST 3] R4 (10d)=${ExactResultFormatter.format(r4, DisplayMode.DEC)}, absErr=${r4.absError}, eff=${r4.effectiveDigits}")
        println("[TEST 3] |((R1+R2)-R1)-R2| = $errD2")
        println("[TEST 3] |((S12+R3)-S12)-R3| = $errD3")
        println("[TEST 3] |((S123+R4)-S123)-R4| = $errD4")
    }

    @Test
    fun `TEST 4 - Provenance e incertezza distinguono conservazione numerica (A), affidabilita (B) e visualizzazione (C)`() {
        val ctx = newCtx()
        val valA = BigDecimal("3.202620093E-58")
        val valB = BigDecimal("-3.072757083E-158")
        val valC = BigDecimal("-2.129616636E-258")
        val valD = BigDecimal("-2.007093287E-358")

        // Scenario 1 (MAX-004): contributi CONSERVATI (A=si), NON AFFIDABILI (B=no), NASCOSTI (C=no)
        val aNoisy = makeApprox(valA, BigDecimal("5.004E-58"))
        val bNoisy = makeApprox(valB, BigDecimal("5.004E-158"))
        val cNoisy = makeApprox(valC, BigDecimal("5.004E-258"))
        val dNoisy = makeApprox(valD, BigDecimal("5.004E-358"))

        val sAB = (NumericArithmetic.add(aNoisy, bNoisy, ctx) as MathResult.Success).value as ApproxDecimal
        val sABC = (NumericArithmetic.add(sAB, cNoisy, ctx) as MathResult.Success).value as ApproxDecimal
        val sABCD = (NumericArithmetic.add(sABC, dNoisy, ctx) as MathResult.Success).value as ApproxDecimal

        // A. Conservazione: B, C, D presenti nel valore interno
        assertEquals(0, sAB.value.subtract(aNoisy.value).compareTo(valB))
        assertEquals(0, sABC.value.subtract(sAB.value).compareTo(valC))
        assertEquals(0, sABCD.value.subtract(sABC.value).compareTo(valD))

        // B. Affidabilità: absError non decresce mai e domina il valore -> effectiveDigits == 0
        assertEquals(Exactness.APPROXIMATE, sABCD.provenance.exactness)
        assertTrue(sAB.absError >= aNoisy.absError, "absError non deve decrescere")
        assertTrue(sABC.absError >= sAB.absError, "absError non deve decrescere")
        assertTrue(sABCD.absError >= sABC.absError, "absError non deve decrescere")
        assertEquals(0, sABCD.effectiveDigits, "Con absError > |value|, effectiveDigits deve essere 0")
        assertTrue(valB.abs() < sABCD.absError, "B è sotto la soglia di incertezza dichiarata")
        assertTrue(valC.abs() < sABCD.absError, "C è sotto la soglia di incertezza dichiarata")
        assertTrue(valD.abs() < sABCD.absError, "D è sotto la soglia di incertezza dichiarata")

        // C. Visualizzazione: nascosto a 10 cifre
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(sABCD, DisplayMode.DEC))

        // Scenario 2 (incertezza piccolissima 1E-400): contributi CONSERVATI (A=si), AFFIDABILI (B=si),
        // ma COMUNQUE NASCOSTI dalla visualizzazione a 10 cifre (C=no)
        val aClean = makeApprox(valA, BigDecimal("1E-400"))
        val bClean = makeApprox(valB, BigDecimal("1E-400"))
        val cClean = makeApprox(valC, BigDecimal("1E-400"))
        val dClean = makeApprox(valD, BigDecimal("1E-400"))

        val cleanSum = (
            NumericArithmetic.add(
                (NumericArithmetic.add(
                    (NumericArithmetic.add(aClean, bClean, ctx) as MathResult.Success).value,
                    cClean,
                    ctx,
                ) as MathResult.Success).value,
                dClean,
                ctx,
            ) as MathResult.Success
            ).value as ApproxDecimal

        // A. Conservato
        assertEquals(0, cleanSum.value.subtract(valA).compareTo(valB.add(valC).add(valD)))
        // B. Affidabile: ~342 cifre affidabili (> 300), quindi B, C e D sono tutti sopra absError!
        assertTrue(cleanSum.effectiveDigits >= 340, "Attese >= 340 cifre affidabili, trovate ${cleanSum.effectiveDigits}")
        assertTrue(valD.abs() > cleanSum.absError, "Anche D (10^-358) è distinguibile da absError (${cleanSum.absError})")
        // C. Visualizzazione: il formatter a 10 cifre nasconde comunque B, C e D
        assertEquals("≈3.202620093E-58", ExactResultFormatter.format(cleanSum, DisplayMode.DEC))

        println("[TEST 4] Scenario MAX-004: absError=${sABCD.absError} (${ApproxDecimal.formatUncertainty(sABCD.absError)}), eff=${sABCD.effectiveDigits}")
        println("[TEST 4] Scenario pulito:  absError=${cleanSum.absError} (${ApproxDecimal.formatUncertainty(cleanSum.absError)}), eff=${cleanSum.effectiveDigits}")
    }
}
