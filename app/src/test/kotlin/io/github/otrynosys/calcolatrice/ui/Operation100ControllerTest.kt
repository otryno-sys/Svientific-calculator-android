package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.number.DisplayMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

class Operation100ControllerTest {

    private val direct = Executor { it.run() }

    @Test
    fun `ciclo precisione 10, 34, 100 cifre ricalcola a 100 cifre e persiste nello storage e nello snapshot`() {
        val storage = InMemoryDisplayModeStorage()
        val controller = CalculatorController(
            workerExecutor = direct,
            uiExecutor = direct,
            displayModeStorage = storage,
            onStateChanged = {},
        )

        assertEquals(10, controller.state.precisionDigits)
        controller.append("π")
        controller.evaluate()
        assertEquals("≈3.141592654", controller.state.result)

        // 10 -> 34 cifre (senza ricalcolo)
        controller.cyclePrecisionPreset()
        assertEquals(34, controller.state.precisionDigits)
        assertTrue(controller.state.showFullPrecision)
        assertEquals("≈3.141592653589793238462643383279503", controller.state.result)
        assertEquals(34, storage.loadPrecisionDigits())

        // 34 -> 100 cifre (ricalcola a 100 cifre)
        controller.cyclePrecisionPreset()
        assertEquals(100, controller.state.precisionDigits)
        assertTrue(controller.state.showFullPrecision)
        assertEquals(
            "≈3.141592653589793238462643383279502884197169399375105820974944592307816406286208998628034825342117068",
            controller.state.result,
        )
        assertEquals(100, storage.loadPrecisionDigits())

        // Round-trip snapshot rotazione/process death conserva 100 cifre
        val restored = controller.snapshot().toUiState()
        assertEquals(100, restored.precisionDigits)
        assertEquals(controller.state.result, restored.result)

        // Verifica ciclo completo: 100 -> 1.000 -> 5.000 -> 10.000 -> 50.000 -> 100.000 -> 10
        val expectedRest = listOf(1_000, 5_000, 10_000, 50_000, 100_000, 10)
        for (expected in expectedRest) {
            controller.cyclePrecisionPreset()
            assertEquals(expected, controller.state.precisionDigits)
            assertEquals(expected, storage.loadPrecisionDigits())
        }
        assertFalse(controller.state.showFullPrecision)
        assertEquals("≈3.141592654", controller.state.result)
    }

    @Test
    fun `persistenza unita angolare e precisione al riavvio del controller`() {
        val storage = InMemoryDisplayModeStorage(
            current = DisplayMode.FRAZ,
            currentAngleUnit = AngleUnit.DEGREES,
            currentPrecisionDigits = 100,
        )
        val controller = CalculatorController(
            workerExecutor = direct,
            uiExecutor = direct,
            displayModeStorage = storage,
            onStateChanged = {},
        )
        assertEquals(DisplayMode.FRAZ, controller.state.displayMode)
        assertEquals(AngleUnit.DEGREES, controller.state.angleUnit)
        assertEquals(100, controller.state.precisionDigits)

        controller.toggleAngleUnit()
        assertEquals(AngleUnit.RADIANS, storage.loadAngleUnit())
    }

    @Test
    fun `controller valuta iperboliche, combinatoria, log2, phi e backspace atomico`() {
        val controller = CalculatorController(
            workerExecutor = direct,
            uiExecutor = direct,
            onStateChanged = {},
        )

        controller.append("nCr(10,3)+nPr(5,2)+log2(8)")
        controller.evaluate()
        assertNull(controller.state.errorMessage)
        assertEquals("143", controller.state.result)

        controller.clear()
        controller.append("asinh(")
        controller.backspace()
        assertEquals("", controller.state.expression)

        controller.append("phi")
        controller.backspace()
        assertEquals("", controller.state.expression)
    }
}
