package io.github.otrynosys.calcolatrice.scientific

import java.math.BigDecimal
import java.math.MathContext

/**
 * Costanti matematiche ad alta precisione verificate contro fonte indipendente.
 *
 * - `PI_360`: percorso rapido in memoria (360 cifre significative, verificate con Machin e Störmer)
 *   per i calcoli ordinari e per `|x| <= 1e200`.
 * - `pi_100000.txt`: risorsa separata offline contenente esattamente **100.000 cifre decimali**
 *   di π (100.001 cifre significative, `"3."` + 100.000 cifre), generata con algoritmo di
 *   Chudnovsky (binary splitting) e verificata cifra per cifra contro la formula indipendente
 *   di Störmer a 4 termini (`44*atan(1/57) + 7*atan(1/239) - 12*atan(1/682) + 24*atan(1/12943)`).
 *   Caricata in modo lazy come singola stringa immutabile in memoria solo quando richiesta.
 */
internal object MathConstants {
    const val PI_DIGITS: Int = 360
    const val PI_AVAILABLE_DECIMAL_PLACES: Int = 100_000
    const val PI_MAX_SIGNIFICANT_DIGITS: Int = PI_AVAILABLE_DECIMAL_PLACES + 1
    const val PI_RESOURCE_PATH: String = "/io/github/otrynosys/calcolatrice/scientific/pi_100000.txt"

    val PI_360: BigDecimal = BigDecimal(
        "3.14159265358979323846264338327950288419716939937510582097494459230781640628620899862803482534211706" +
            "7982148086513282306647093844609550582231725359408128481117450284102701938521105559644622948954930381" +
            "9644288109756659334461284756482337867831652712019091456485669234603486104543266482133936072602491412" +
            "7372458700660631558817488152092096282925409171536436789259036",
    )

    /**
     * Singola copia immutabile in memoria della risorsa offline `pi_100000.txt`, caricata
     * pigramente al primo accesso oltre [PI_DIGITS] cifre (evita copie multiple in RAM).
     */
    val pi100kString: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val stream = MathConstants::class.java.getResourceAsStream(PI_RESOURCE_PATH)
            ?: error("Risorsa offline mancante: $PI_RESOURCE_PATH")
        stream.bufferedReader(Charsets.US_ASCII).use { it.readText().trim() }.also { raw ->
            check(raw.startsWith("3.") && raw.length == 2 + PI_AVAILABLE_DECIMAL_PLACES) {
                "Risorsa π non valida: lunghezza attesa ${2 + PI_AVAILABLE_DECIMAL_PLACES}, trovata ${raw.length}"
            }
        }
    }

    val E_130: BigDecimal = BigDecimal(
        "2.7182818284590452353602874713526624977572470936999595749669676277240766303535475945713821785251664274" +
            "274663919320030599218174135966",
    )

    val LN2_130: BigDecimal = BigDecimal(
        "0.6931471805599453094172321214581765680755001343602552541206800094933936219696947156058633269964186875" +
            "420014810205706857336855202357",
    )

    val LN10_130: BigDecimal = BigDecimal(
        "2.3025850929940456840179914546843642076011014886287729760333279009675726096773524802359972050895982983" +
            "419677840422862486334095254650",
    )

    const val TRIG_MAX_LIMIT_LABEL: String = "1e200"
    val TRIG_MAX_ABS_RAD: BigDecimal = BigDecimal.ONE.scaleByPowerOfTen(200)

    /**
     * Restituisce π con precisione adattiva secondo [mc], allocando solo il prefisso necessario
     * dalla risorsa offline quando `mc.precision > PI_DIGITS`.
     */
    fun pi(mc: MathContext): BigDecimal {
        val p = mc.precision
        if (p == 0) return BigDecimal(pi100kString)
        if (p <= PI_DIGITS) return PI_360.round(mc)
        require(p <= PI_MAX_SIGNIFICANT_DIGITS) {
            "Richieste $p cifre di π oltre il massimo disponibile ($PI_MAX_SIGNIFICANT_DIGITS)"
        }
        val sliceDigits = minOf(p + 4, PI_MAX_SIGNIFICANT_DIGITS)
        // sliceDigits include la cifra intera '3'; +1 per il punto decimale '.'
        return BigDecimal(pi100kString.substring(0, sliceDigits + 1)).round(mc)
    }

    /**
     * Restituisce π con precisione arbitraria (usando `PI_360` fino a 360 cifre, `pi_100000.txt`
     * fino a 100.001 cifre, e Gauss-Legendre in cache oltre 100.001 cifre per le cifre di guardia
     * interne durante valutazioni trascendenti a 100.000 cifre).
     */
    fun piExtended(
        mc: MathContext,
        context: io.github.otrynosys.calcolatrice.kernel.ExecutionContext? = null,
    ): BigDecimal? {
        val p = mc.precision
        if (p == 0 || p <= PI_MAX_SIGNIFICANT_DIGITS) return pi(mc)
        if (context?.checkpoint() != null) return null
        val target = p + 16
        cachedPiExtended?.let { (cachedPrec, cachedVal) ->
            if (cachedPrec >= target) return cachedVal.round(mc)
        }
        val computed = synchronized(constLock) {
            cachedPiExtended?.let { (cachedPrec, cachedVal) ->
                if (cachedPrec >= target) return@synchronized cachedVal
            }
            val workMc = MathContext(target + 16, java.math.RoundingMode.HALF_EVEN)
            val valPi = HighPrecisionAgmMath.piGaussLegendre(workMc, context) ?: return@synchronized null
            cachedPiExtended = Pair(target, valPi)
            valPi
        } ?: return null
        return computed.round(mc)
    }

    /** Restituisce π troncato esattamente a [decimalPlaces] cifre decimali (`0..100_000`). */
    fun piWithDecimalPlaces(decimalPlaces: Int): BigDecimal {
        require(decimalPlaces in 0..PI_AVAILABLE_DECIMAL_PLACES) {
            "decimalPlaces deve essere compreso tra 0 e $PI_AVAILABLE_DECIMAL_PLACES"
        }
        val endIdx = if (decimalPlaces == 0) 1 else 2 + decimalPlaces
        return BigDecimal(pi100kString.substring(0, endIdx))
    }

    fun halfPi(mc: MathContext): BigDecimal {
        val p = mc.precision
        if (p in 1..PI_DIGITS) return PI_360.divide(TWO, mc)
        if (p > PI_MAX_SIGNIFICANT_DIGITS) {
            val extPi = piExtended(MathContext(p + 8, mc.roundingMode)) ?: pi(MathContext(PI_MAX_SIGNIFICANT_DIGITS, mc.roundingMode))
            return extPi.divide(TWO, mc)
        }
        val extPrec = if (p == 0) PI_MAX_SIGNIFICANT_DIGITS else minOf(p + 4, PI_MAX_SIGNIFICANT_DIGITS)
        val extPi = pi(MathContext(extPrec, mc.roundingMode))
        return extPi.divide(TWO, mc)
    }

    private const val FAST_CONST_DIGITS: Int = 130

    @Volatile
    private var cachedPiExtended: Pair<Int, BigDecimal>? = null

    @Volatile
    private var cachedE: Pair<Int, BigDecimal>? = null

    @Volatile
    private var cachedLn2: Pair<Int, BigDecimal>? = null

    @Volatile
    private var cachedLn10: Pair<Int, BigDecimal>? = null

    private val constLock = Any()

    fun e(mc: MathContext, context: io.github.otrynosys.calcolatrice.kernel.ExecutionContext? = null): BigDecimal? {
        val p = mc.precision
        if (p in 1..FAST_CONST_DIGITS) return E_130.round(mc)
        if (context?.checkpoint() != null) return null
        val target = if (p == 0) FAST_CONST_DIGITS else p + 12
        cachedE?.let { (cachedPrec, cachedVal) ->
            if (cachedPrec >= target) return cachedVal.round(mc)
        }
        val computed = synchronized(constLock) {
            cachedE?.let { (cachedPrec, cachedVal) ->
                if (cachedPrec >= target) return@synchronized cachedVal
            }
            val workMc = MathContext(target + 16, java.math.RoundingMode.HALF_EVEN)
            val valE = if (target > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
                val ctx = context ?: io.github.otrynosys.calcolatrice.kernel.ExecutionContext()
                HighPrecisionAgmMath.expNewton(BigDecimal.ONE, workMc, ctx)
            } else {
                computeE(workMc, context)
            } ?: return@synchronized null
            cachedE = Pair(target, valE)
            valE
        } ?: return null
        return computed.round(mc)
    }

    fun ln2(mc: MathContext, context: io.github.otrynosys.calcolatrice.kernel.ExecutionContext? = null): BigDecimal? {
        val p = mc.precision
        if (p in 1..FAST_CONST_DIGITS) return LN2_130.round(mc)
        if (context?.checkpoint() != null) return null
        val target = if (p == 0) FAST_CONST_DIGITS else p + 12
        cachedLn2?.let { (cachedPrec, cachedVal) ->
            if (cachedPrec >= target) return@ln2 cachedVal.round(mc)
        }
        val computed = synchronized(constLock) {
            cachedLn2?.let { (cachedPrec, cachedVal) ->
                if (cachedPrec >= target) return@synchronized cachedVal
            }
            val workMc = MathContext(target + 16, java.math.RoundingMode.HALF_EVEN)
            val ctx = context ?: io.github.otrynosys.calcolatrice.kernel.ExecutionContext()
            val valLn2 = if (target > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
                HighPrecisionAgmMath.ln2Agm(workMc, ctx)
            } else {
                BigDecimalMath.lnDirect(TWO, workMc, ctx)
            } ?: return@synchronized null
            cachedLn2 = Pair(target, valLn2)
            valLn2
        } ?: return null
        return computed.round(mc)
    }

    fun ln10(mc: MathContext, context: io.github.otrynosys.calcolatrice.kernel.ExecutionContext? = null): BigDecimal? {
        val p = mc.precision
        if (p in 1..FAST_CONST_DIGITS) return LN10_130.round(mc)
        if (context?.checkpoint() != null) return null
        val target = if (p == 0) FAST_CONST_DIGITS else p + 12
        cachedLn10?.let { (cachedPrec, cachedVal) ->
            if (cachedPrec >= target) return@ln10 cachedVal.round(mc)
        }
        val computed = synchronized(constLock) {
            cachedLn10?.let { (cachedPrec, cachedVal) ->
                if (cachedPrec >= target) return@synchronized cachedVal
            }
            val workMc = MathContext(target + 16, java.math.RoundingMode.HALF_EVEN)
            val ctx = context ?: io.github.otrynosys.calcolatrice.kernel.ExecutionContext()
            val ln2Val = ln2(workMc, ctx) ?: return@synchronized null
            val ln125 = if (target > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
                HighPrecisionAgmMath.lnAgm(BigDecimal("1.25"), workMc, ctx)
            } else {
                BigDecimalMath.lnDirect(BigDecimal("1.25"), workMc, ctx)
            } ?: return@synchronized null
            val valLn10 = ln125.add(THREE.multiply(ln2Val, workMc), workMc)
            cachedLn10 = Pair(target, valLn10)
            valLn10
        } ?: return null
        return computed.round(mc)
    }

    /** Calcola `e = exp(1/2^m)^(2^m)` via serie di Taylor rispettando il [context] del chiamante. */
    private fun computeE(
        workMc: MathContext,
        context: io.github.otrynosys.calcolatrice.kernel.ExecutionContext?,
    ): BigDecimal? {
        val m = when {
            workMc.precision <= 300 -> 8
            workMc.precision <= 1_500 -> 14
            else -> 20
        }
        val x = BigDecimal.ONE.divide(BigDecimal.valueOf(1L shl m), workMc)
        val tol = BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 2))
        var sum = BigDecimal.ONE
        var term = BigDecimal.ONE
        var n = 1L
        while (true) {
            if (context?.checkpoint() != null) return null
            term = term.multiply(x, workMc).divide(BigDecimal.valueOf(n), workMc)
            sum = sum.add(term, workMc)
            if (term.abs().compareTo(tol) <= 0) break
            n++
        }
        var res = sum
        repeat(m) {
            if (context?.checkpoint() != null) return null
            res = res.multiply(res, workMc)
        }
        return res
    }

    val TWO: BigDecimal = BigDecimal.valueOf(2L)
    val THREE: BigDecimal = BigDecimal.valueOf(3L)
    val HALF: BigDecimal = BigDecimal("0.5")
    val ONE_EIGHTY: BigDecimal = BigDecimal.valueOf(180L)
}
