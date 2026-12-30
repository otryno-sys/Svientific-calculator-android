package io.github.otrynosys.calcolatrice.number

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

class ExactResultFormatterTest {

    @Test
    fun `decimali finiti sono mostrati esattamente senza indicatore di approssimazione`() {
        assertEquals("0.3", ExactResultFormatter.format(ExactNumber.of(3, 10), DisplayMode.DEC))
        assertEquals("0.5", ExactResultFormatter.format(ExactNumber.of(1, 2), DisplayMode.DEC))
        assertEquals("0.125", ExactResultFormatter.format(ExactNumber.of(1, 8), DisplayMode.DEC))
        assertEquals("-1.75", ExactResultFormatter.format(ExactNumber.of(-7, 4), DisplayMode.DEC))
        assertEquals("0.0009765625", ExactResultFormatter.format(ExactNumber.of(1, 1024), DisplayMode.DEC))
        assertEquals("4", ExactResultFormatter.format(ExactInteger.of(4), DisplayMode.DEC))
        assertEquals("0", ExactResultFormatter.format(ExactInteger.ZERO, DisplayMode.DEC))
        assertEquals("-12", ExactResultFormatter.format(ExactInteger.of(-12), DisplayMode.DEC))
    }

    @Test
    fun `decimali periodici sono arrotondati alla decima cifra con HALF_UP e prefisso circa`() {
        assertEquals("≈0.3333333333", ExactResultFormatter.format(ExactNumber.of(1, 3), DisplayMode.DEC))
        assertEquals("≈3.1428571429", ExactResultFormatter.format(ExactNumber.of(22, 7), DisplayMode.DEC))
        assertEquals("≈0.6666666667", ExactResultFormatter.format(ExactNumber.of(2, 3), DisplayMode.DEC))
        assertEquals("≈-3.1428571429", ExactResultFormatter.format(ExactNumber.of(-22, 7), DisplayMode.DEC))
        assertEquals("≈0.1666666667", ExactResultFormatter.format(ExactNumber.of(1, 6), DisplayMode.DEC))
        assertEquals("≈0.4545454545", ExactResultFormatter.format(ExactNumber.of(5, 11), DisplayMode.DEC))
        assertEquals("≈0.5454545455", ExactResultFormatter.format(ExactNumber.of(6, 11), DisplayMode.DEC))
    }

    @Test
    fun `eliminazione degli zeri finali inutili anche dopo arrotondamento di periodici`() {
        // 299999999999 / 300000000000 = 0.99999999999666... -> arrotondato a 10 cifre = 1 (senza .0000000000), con ≈.
        val nearOne = ExactNumber.of(BigInteger("299999999999"), BigInteger("300000000000"))
        assertEquals("≈1", ExactResultFormatter.format(nearOne, DisplayMode.DEC))

        // 1 / 300000000000 = 0.00000000000333... -> arrotondato a 10 cifre = 0 (senza .0000000000), con ≈.
        val nearZero = ExactNumber.of(BigInteger.ONE, BigInteger("300000000000"))
        assertEquals("≈0", ExactResultFormatter.format(nearZero, DisplayMode.DEC))
    }

    @Test
    fun `modalita FRAZ mostra sempre la frazione esatta e ridotta senza circa`() {
        assertEquals("3/10", ExactResultFormatter.format(ExactNumber.of(3, 10), DisplayMode.FRAZ))
        assertEquals("1/2", ExactResultFormatter.format(ExactNumber.of(1, 2), DisplayMode.FRAZ))
        assertEquals("1/8", ExactResultFormatter.format(ExactNumber.of(1, 8), DisplayMode.FRAZ))
        assertEquals("1/3", ExactResultFormatter.format(ExactNumber.of(1, 3), DisplayMode.FRAZ))
        assertEquals("22/7", ExactResultFormatter.format(ExactNumber.of(22, 7), DisplayMode.FRAZ))
        assertEquals("4", ExactResultFormatter.format(ExactInteger.of(4), DisplayMode.FRAZ))
        assertFalse(ExactResultFormatter.format(ExactNumber.of(1, 3), DisplayMode.FRAZ)!!.startsWith("≈"))
        assertTrue(ExactResultFormatter.format(ExactNumber.of(1, 3), DisplayMode.DEC)!!.startsWith("≈"))
    }
}
