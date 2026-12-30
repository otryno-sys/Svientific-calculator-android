package io.github.otrynosys.calcolatrice.number

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigInteger

class ExactRationalTest {

    @Test
    fun `normalizza segno, gcd e zero unico`() {
        val a = ExactRational.of(6, -9)
        assertEquals(BigInteger.valueOf(-2), a.numerator)
        assertEquals(BigInteger.valueOf(3), a.denominator)
        assertFalse(a.isInteger)
        assertEquals(-1, a.signum)
        assertEquals("-2/3", a.toString())

        val z = ExactRational.of(0, -42)
        assertEquals(ExactInteger.ZERO, z)
        assertTrue(z is ExactInteger)
        assertEquals(BigInteger.ZERO, z.numerator)
        assertEquals(BigInteger.ONE, z.denominator)
        assertTrue(z.isInteger)
        assertEquals("0", z.toString())

        val i = ExactRational.of(-12, 4)
        assertTrue(i is ExactInteger)
        assertEquals(ExactInteger.of(-3), i)
        assertEquals("-3", i.toString())
    }

    @Test
    fun `denominatore zero lancia IllegalArgumentException`() {
        assertThrows(IllegalArgumentException::class.java) {
            ExactRational.of(1, 0)
        }
    }

    @Test
    fun `ordinamento e uguaglianza coerenti`() {
        assertTrue(ExactRational.of(1, 3) < ExactRational.of(1, 2))
        assertEquals(ExactRational.of(2, 4), ExactRational.of(1, 2))
        assertEquals(ExactRational.of(2, 4).hashCode(), ExactRational.of(1, 2).hashCode())
    }
}
