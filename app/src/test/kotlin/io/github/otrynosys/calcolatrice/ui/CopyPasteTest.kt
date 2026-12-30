package io.github.otrynosys.calcolatrice.ui

import androidx.lifecycle.SavedStateHandle
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

/**
 * Test completi per supporto copia/incolla, compatibilità Unicode, sicurezza clipboard
 * e conservazione dello stato su rotazione dopo l'incolla (Incarico 006).
 */
class CopyPasteTest {

    private val directExecutor = Executor { it.run() }

    @Test
    fun `la clipboard non viene mai letta senza un'azione esplicita dell'utente`() {
        val clipboard = InMemoryClipboardGateway(ClipboardReadResult.Text("2+2"))
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )
        controller.append("1+1")
        controller.evaluate()
        controller.toggleDisplayMode()
        controller.clear()

        assertEquals(0, clipboard.readCount, "La clipboard non deve essere letta implicitamente")
    }

    @Test
    fun `incolla di espressione semplice non esegue automaticamente ed e modificabile`() {
        val clipboard = InMemoryClipboardGateway()
        clipboard.setText("  2+3*4  ")

        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        controller.pasteFromClipboard()
        assertEquals(1, clipboard.readCount)
        assertEquals("2+3×4", controller.state.expression)
        assertEquals("", controller.state.result, "L'incolla non deve eseguire il calcolo automaticamente")
        assertTrue(controller.state.isEditing)
        assertNull(controller.state.errorMessage)

        // Modifica successiva e valutazione esplicita.
        controller.append("+1")
        assertEquals("2+3×4+1", controller.state.expression)
        controller.evaluate()
        assertEquals("15", controller.state.result)
    }

    @Test
    fun `incolla di espressione scientifica e test matematico principale vengono valutati correttamente`() {
        val clipboard = InMemoryClipboardGateway()
        clipboard.setText("sin(π÷6) + ln(e) + log(10) + √(9) + 5!")

        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        controller.pasteFromClipboard()
        assertEquals("sin(π÷6) + ln(e) + log(10) + √(9) + 5!", controller.state.expression)
        assertEquals("", controller.state.result)

        controller.evaluate()
        assertEquals("125.5", controller.state.result)
        assertNull(controller.state.errorMessage)
        controller.toggleDisplayMode()
        assertEquals("251/2", controller.state.result)

        // Test matematico principale incollato e valutato tramite l'app.
        controller.setDisplayMode(DisplayMode.DEC)
        controller.clear()
        clipboard.setText("((√(2)^8 - 3^4) / (5/7 + 2/3)) + (sin(π/7)^2 + cos(π/7)^2) × ln(e^3) - √(81/16) + 7!/(5!×2!)")
        controller.pasteFromClipboard()
        controller.evaluate()
        assertEquals("≈-25.31896552", controller.state.result)
        assertNull(controller.state.errorMessage)
        controller.togglePrecisionMode()
        assertTrue(controller.state.result.startsWith("≈-25.318965517241379310344827586"))
    }

    @Test
    fun `incolla di frazioni e cambio modalita DEC e FRAZ`() {
        val clipboard = InMemoryClipboardGateway()
        clipboard.setText("(1/3)+(1/6)")

        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        controller.pasteFromClipboard()
        assertEquals("(1/3)+(1/6)", controller.state.expression)
        controller.evaluate()
        assertEquals("0.5", controller.state.result)

        controller.toggleDisplayMode()
        assertEquals("1/2", controller.state.result)
    }

    @Test
    fun `incolla di espressione con parentesi annidate e caratteri Unicode matematici`() {
        val clipboard = InMemoryClipboardGateway()
        clipboard.setText("(((2+3)×(4−1))^2)÷5\n")

        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        controller.pasteFromClipboard()
        assertEquals("(((2+3)×(4−1))^2)÷5", controller.state.expression)
        controller.evaluate()
        assertEquals("45", controller.state.result)
    }

    @Test
    fun `clipboard vuota e contenuto non testuale non alterano i dati gia inseriti`() {
        val clipboard = InMemoryClipboardGateway(ClipboardReadResult.Empty)
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )
        controller.append("7+8")

        controller.pasteFromClipboard()
        assertEquals("7+8", controller.state.expression)
        assertEquals("Appunti vuoti.", controller.state.statusMessage)

        clipboard.setContent(ClipboardReadResult.NonText)
        controller.pasteFromClipboard()
        assertEquals("7+8", controller.state.expression)
        assertEquals("Contenuto negli appunti non testuale.", controller.state.statusMessage)
    }

    @Test
    fun `input non valido o troppo lungo non provoca crash ne perdita dei dati gia inseriti`() {
        val clipboard = InMemoryClipboardGateway()
        val budget = ComputationBudget(maxInputChars = 30)
        val controller = CalculatorController(
            budget = budget,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )
        controller.append("2+3")

        // Testo troppo lungo: preserva "2+3" e segnala errore chiaro.
        clipboard.setText("1+".repeat(30))
        controller.pasteFromClipboard()
        assertEquals("2+3", controller.state.expression)
        assertNotNull(controller.state.errorMessage)
        assertTrue(controller.state.errorMessage!!.contains("troppo lungo", ignoreCase = true))

        // Input sintatticamente malformato: incollato senza crash, errore comprensibile su evaluate().
        controller.clear()
        clipboard.setText("2+*3")
        controller.pasteFromClipboard()
        assertEquals("2+×3", controller.state.expression)
        controller.evaluate()
        assertNotNull(controller.state.errorMessage)
    }

    @Test
    fun `copia dell'espressione e copia del risultato producono testo riutilizzabile`() {
        val clipboard = InMemoryClipboardGateway()
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        // Copia espressione.
        controller.append("1/3")
        controller.copyExpression()
        assertEquals("1/3", clipboard.lastWrittenText)
        assertEquals("Espressione copiata.", controller.state.statusMessage)

        // Copia risultato approssimato in DEC: rimuove il prefisso visivo ≈ per uso in altre app.
        controller.evaluate()
        assertEquals("≈0.3333333333", controller.state.result)
        controller.copyResult()
        assertEquals("0.3333333333", clipboard.lastWrittenText)
        assertEquals("Risultato copiato.", controller.state.statusMessage)

        // Copia risultato esatto in FRAZ.
        controller.toggleDisplayMode()
        assertEquals("1/3", controller.state.result)
        controller.copyResult()
        assertEquals("1/3", clipboard.lastWrittenText)
    }

    @Test
    fun `rotazione dopo l'incolla conserva espressione incollata, Ans, M e modalita`() {
        val handle = SavedStateHandle()
        val storage = InMemoryDisplayModeStorage()
        val clipboard = InMemoryClipboardGateway()

        val vmBefore = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            clipboardGateway = clipboard,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        vmBefore.append("1/2")
        vmBefore.evaluate()
        vmBefore.setMemory(ExactNumber.of(3, 4))
        vmBefore.toggleDisplayMode() // FRAZ
        vmBefore.clear()

        clipboard.setText("(10×5)÷2−3")
        vmBefore.pasteFromClipboard()
        vmBefore.append("+1")
        assertEquals("(10×5)÷2−3+1", vmBefore.uiState.value.expression)
        assertTrue(vmBefore.uiState.value.isEditing)

        // Simulazione rotazione / ricreazione Activity con lo stesso SavedStateHandle.
        val vmAfter = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            clipboardGateway = clipboard,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        assertEquals("(10×5)÷2−3+1", vmAfter.uiState.value.expression)
        assertTrue(vmAfter.uiState.value.isEditing)
        assertEquals(ExactNumber.of(1, 2), vmAfter.uiState.value.ans)
        assertEquals(ExactNumber.of(3, 4), vmAfter.uiState.value.memory)
        assertEquals(DisplayMode.FRAZ, vmAfter.uiState.value.displayMode)

        // L'espressione incollata sopravvissuta alla rotazione è valutabile correttamente.
        vmAfter.evaluate()
        assertEquals("23", vmAfter.uiState.value.result)
    }
}
