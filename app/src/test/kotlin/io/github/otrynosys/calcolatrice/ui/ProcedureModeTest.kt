package io.github.otrynosys.calcolatrice.ui

import androidx.lifecycle.SavedStateHandle
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.TraceLevel
import io.github.otrynosys.calcolatrice.number.ExactInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

/**
 * Test dedicati all'Incarico 012: modalità lettura Proced., copia del procedimento nei tre livelli
 * (Essenziale, Completo, Tecnico), copia espressione/risultato in modalità lettura, procedimenti
 * brevi/lunghi/con errore, invarianza dello stato e assenza di rivalutazioni involontarie.
 */
class ProcedureModeTest {

    private val directExecutor = Executor { it.run() }

    @Test
    fun `apertura, chiusura e riapertura Proced conservano espressione, risultato, Ans, M, livello senza rivalutazioni`() {
        var workerRuns = 0
        val clipboard = InMemoryClipboardGateway()
        val controller = CalculatorController(
            workerExecutor = Executor { task ->
                workerRuns++
                task.run()
            },
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        controller.setMemory(ExactInteger.of(7))
        controller.replaceExpression("2+3*4")
        controller.evaluate()
        assertEquals(1, workerRuns)
        assertEquals("14", controller.state.result)
        assertFalse(controller.state.isProcedureVisible)

        // Apertura modalità lettura (1 esecuzione trace dedicata)
        controller.toggleProcedurePanel()
        assertEquals(2, workerRuns)
        assertTrue(controller.state.isProcedureVisible)
        assertNotNull(controller.state.procedureTrace)

        // Cambio livello -> Completo -> Tecnico senza ricalcolo
        controller.setTraceLevel(TraceLevel.COMPLETE)
        controller.setTraceLevel(TraceLevel.TECHNICAL)
        assertEquals(2, workerRuns)

        // Chiusura Proced.: ripristina calcolatrice, conserva espressione, risultato, Ans, M e traceLevel, zero ricalcoli
        controller.closeProcedurePanel()
        assertFalse(controller.state.isProcedureVisible)
        assertEquals("2+3×4", controller.state.expression)
        assertEquals("14", controller.state.result)
        assertEquals(ExactInteger.of(14), controller.state.ans)
        assertEquals(ExactInteger.of(7), controller.state.memory)
        assertEquals(TraceLevel.TECHNICAL, controller.state.traceLevel)
        assertEquals(1, controller.state.history.size)
        assertEquals(2, workerRuns)

        // Riapertura Proced. sulla stessa espressione: riusa la traccia già pronta senza ricalcolare
        controller.toggleProcedurePanel()
        assertTrue(controller.state.isProcedureVisible)
        assertEquals(2, workerRuns)
        assertEquals(0, clipboard.readCount, "Nessuna lettura automatica degli appunti")
    }

    @Test
    fun `copia procedimento nei tre livelli e copia espressione e risultato in modalita lettura`() {
        var workerRuns = 0
        val clipboard = InMemoryClipboardGateway()
        val controller = CalculatorController(
            workerExecutor = Executor { task ->
                workerRuns++
                task.run()
            },
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        val expr = "sqrt(144) + sin(10^100 + 1) + cos(10^100 + 1) + ln(e^10) + 10!"
        controller.replaceExpression(expr)
        controller.evaluate()
        assertEquals(1, workerRuns)
        assertEquals("≈3628820.83", controller.state.result)

        controller.toggleProcedurePanel()
        assertEquals(2, workerRuns)
        assertTrue(controller.state.isProcedureVisible)

        // 1. Copia in livello Essenziale
        controller.setTraceLevel(TraceLevel.ESSENTIAL)
        controller.copyProcedure()
        val essentialText = clipboard.lastWrittenText!!
        assertEquals("Procedimento copiato.", controller.state.statusMessage)
        assertTrue(essentialText.contains("Espressione: $expr"))
        assertTrue(essentialText.contains("Risultato: ≈3628820.83"))
        assertTrue(essentialText.contains("Livello: Essenziale"))
        assertTrue(essentialText.contains("Passaggi:"))
        assertFalse(essentialText.contains("Riduzione trig:"), "I metadati tecnici non devono comparire in Essenziale")

        // 2. Copia in livello Completo
        controller.setTraceLevel(TraceLevel.COMPLETE)
        controller.copyProcedure()
        val completeText = clipboard.lastWrittenText!!
        assertTrue(completeText.contains("Livello: Completo"))
        assertTrue(completeText.length > essentialText.length, "Completo deve includere anche gli step aritmetici intermedi")
        assertFalse(completeText.contains("Riduzione trig:"), "I metadati tecnici non devono comparire in Completo")

        // 3. Copia in livello Tecnico
        controller.setTraceLevel(TraceLevel.TECHNICAL)
        controller.copyProcedure()
        val technicalText = clipboard.lastWrittenText!!
        assertTrue(technicalText.contains("Livello: Tecnico"))
        assertTrue(technicalText.contains("Tipo: ApproxDecimal"))
        assertTrue(technicalText.contains("Provenance: APPROXIMATE"))
        assertTrue(technicalText.contains("Precisione: 50 (guardia 16)"))
        assertTrue(technicalText.contains("Riduzione trig: π=360 cifre, q=100 cifre"))

        // 4. Copia espressione e copia risultato direttamente in modalità lettura
        controller.copyExpression()
        assertEquals(expr, clipboard.lastWrittenText)
        assertEquals("Espressione copiata.", controller.state.statusMessage)

        controller.copyResult()
        assertEquals("3628820.83", clipboard.lastWrittenText)
        assertEquals("Risultato copiato.", controller.state.statusMessage)

        // Nessuna rivalutazione aggiuntiva e nessuna lettura automatica degli appunti
        assertEquals(2, workerRuns)
        assertEquals(0, clipboard.readCount)
    }

    @Test
    fun `copia procedimento include avviso di troncamento su tracce lunghe e dettagli errore su fallimenti`() {
        val clipboard = InMemoryClipboardGateway()
        val budget = ComputationBudget(
            maxInputChars = 3_000,
            maxTokens = 2_000,
            maxAstNodes = 2_000,
            maxAstHeight = 600,
            maxParserRecursionDepth = 600,
        )
        val controller = CalculatorController(
            budget = budget,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )

        // Procedimento lungo (> 500 step -> troncato)
        val longExpr = (1..551).joinToString("+") { "1" }
        controller.replaceExpression(longExpr)
        controller.evaluate()
        assertEquals("551", controller.state.result)
        controller.toggleProcedurePanel()
        controller.copyProcedure()
        val longText = clipboard.lastWrittenText!!
        assertTrue(longText.contains("Avviso: traccia troncata al limite di 500 passaggi."))

        // Procedimento con errore di limite
        controller.clear()
        controller.replaceExpression("√(144) + sin(10^201)")
        controller.evaluate()
        controller.toggleProcedurePanel()
        controller.copyProcedure()
        val errText = clipboard.lastWrittenText!!
        assertTrue(errText.contains("Esito: Errore"))
        assertTrue(errText.contains("√(144) = 12"))
        assertTrue(errText.contains("Errore:"))
        assertTrue(errText.contains("1e200"))
    }

    @Test
    fun `rotazione con ViewModel e SavedStateHandle conserva espressione, risultato, Ans, M e traceLevel`() {
        val handle = SavedStateHandle()
        val storage = InMemoryDisplayModeStorage()
        val clipboard = InMemoryClipboardGateway()

        val vm1 = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            clipboardGateway = clipboard,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        vm1.setMemory(ExactInteger.of(5))
        vm1.replaceExpression("sin(π/6) + 2")
        vm1.evaluate()
        vm1.toggleProcedurePanel()
        vm1.setTraceLevel(TraceLevel.TECHNICAL)

        val vm2 = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            clipboardGateway = clipboard,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        assertEquals("sin(π/6) + 2", vm2.uiState.value.expression)
        assertEquals("2.5", vm2.uiState.value.result)
        assertEquals(ExactInteger.of(5), vm2.uiState.value.memory)
        assertEquals(TraceLevel.TECHNICAL, vm2.uiState.value.traceLevel)
    }
}
