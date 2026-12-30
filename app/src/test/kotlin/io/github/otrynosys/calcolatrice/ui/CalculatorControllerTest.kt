package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class CalculatorControllerTest {

    private val directExecutor = Executor { it.run() }

    @Test
    fun `inserimento tasti, simbolo moltiplicazione, backspace e clear aggiornano lo stato`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

        // Modalità predefinita alla prima installazione: DEC.
        assertEquals(DisplayMode.DEC, controller.state.displayMode)

        controller.append("1")
        controller.append("/")
        controller.append("3")
        controller.append("+")
        controller.append("1")
        controller.append("/")
        controller.append("6")
        assertEquals("1/3+1/6", controller.state.expression)
        assertTrue(controller.state.isEditing)

        controller.evaluate()
        assertEquals("0.5", controller.state.result)
        assertEquals(ExactNumber.of(1, 2), controller.state.lastExactResult)
        assertEquals(ExactNumber.of(1, 2), controller.state.ans)
        assertFalse(controller.state.isEditing)
        assertNull(controller.state.errorMessage)
        assertFalse(controller.state.isCalculating)

        // Cambio modalità dopo il calcolo senza rieseguire evaluate().
        controller.toggleDisplayMode()
        assertEquals(DisplayMode.FRAZ, controller.state.displayMode)
        assertEquals("1/2", controller.state.result)
        assertEquals(ExactNumber.of(1, 2), controller.state.lastExactResult)
        assertEquals(ExactNumber.of(1, 2), controller.state.ans)

        controller.append(" mod ")
        controller.backspace()
        assertEquals("1/3+1/6", controller.state.expression)

        controller.append("abs(")
        controller.backspace()
        assertEquals("1/3+1/6", controller.state.expression)

        // clear() pulisce display ma conserva displayMode, Ans e memoria M.
        controller.setMemory(ExactNumber.of(7, 5))
        controller.clear()
        assertEquals("", controller.state.expression)
        assertEquals("", controller.state.result)
        assertNull(controller.state.lastExactResult)
        assertTrue(controller.state.isEditing)
        assertEquals(DisplayMode.FRAZ, controller.state.displayMode)
        assertEquals(ExactNumber.of(1, 2), controller.state.ans)
        assertEquals(ExactNumber.of(7, 5), controller.state.memory)
    }

    @Test
    fun `risultati attesi DEC e FRAZ e cambio modalita dopo il calcolo senza alterare valori esatti`() {
        val storage = InMemoryDisplayModeStorage()
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            displayModeStorage = storage,
            onStateChanged = {},
        )
        controller.setMemory(ExactNumber.of(1, 3))

        val cases = listOf(
            Triple("0.1+0.2", "0.3", "3/10"),
            Triple("1/2", "0.5", "1/2"),
            Triple("1/8", "0.125", "1/8"),
            Triple("1/3", "≈0.3333333333", "1/3"),
            Triple("22/7", "≈3.1428571429", "22/7"),
        )

        for ((expr, expectedDec, expectedFraz) in cases) {
            controller.setDisplayMode(DisplayMode.DEC)
            controller.clear()
            controller.append(expr)
            controller.evaluate()
            assertEquals(expectedDec, controller.state.result, "DEC per $expr")
            val exactAfterEval = controller.state.lastExactResult
            assertNotNull(exactAfterEval)

            // Toggle DEC -> FRAZ senza ripetere il calcolo.
            controller.toggleDisplayMode()
            assertEquals(expectedFraz, controller.state.result, "FRAZ per $expr")
            assertEquals(exactAfterEval, controller.state.lastExactResult)
            assertEquals(exactAfterEval, controller.state.ans)
            assertEquals(ExactNumber.of(1, 3), controller.state.memory)

            // Toggle FRAZ -> DEC senza ripetere il calcolo.
            controller.toggleDisplayMode()
            assertEquals(expectedDec, controller.state.result, "Ritorno a DEC per $expr")
            assertEquals(exactAfterEval, controller.state.lastExactResult)
        }
    }

    @Test
    fun `persistenza della modalita DEC o FRAZ dopo chiusura e riapertura`() {
        val storage = InMemoryDisplayModeStorage()

        val firstRun = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            displayModeStorage = storage,
            onStateChanged = {},
        )
        assertEquals(DisplayMode.DEC, firstRun.state.displayMode)

        firstRun.toggleDisplayMode()
        assertEquals(DisplayMode.FRAZ, firstRun.state.displayMode)

        // Simulazione riavvio app: nuovo controller con lo stesso storage persistente.
        val secondRun = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            displayModeStorage = storage,
            onStateChanged = {},
        )
        assertEquals(DisplayMode.FRAZ, secondRun.state.displayMode)
        secondRun.append("1/3")
        secondRun.evaluate()
        assertEquals("1/3", secondRun.state.result)
    }

    @Test
    fun `moltiplicazione visualizzata con simbolo × e valutata correttamente`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )
        controller.append("6")
        controller.append("×")
        controller.append("7")
        assertEquals("6×7", controller.state.expression)
        controller.evaluate()
        assertEquals("42", controller.state.result)

        // Anche un eventuale '*' viene normalizzato a '×' nella visualizzazione.
        controller.clear()
        controller.append("3*4")
        assertEquals("3×4", controller.state.expression)
        controller.evaluate()
        assertEquals("12", controller.state.result)
    }

    @Test
    fun `valutazione eseguita fuori dal thread chiamante`() {
        val callerThread = Thread.currentThread().name
        val workerThreadRef = AtomicReference<String>()
        val done = CountDownLatch(1)

        val worker = Executors.newSingleThreadExecutor { r ->
            Thread(r, "test-calc-worker").apply { isDaemon = true }
        }
        try {
            val controller = CalculatorController(
                workerExecutor = Executor { task ->
                    worker.execute {
                        workerThreadRef.set(Thread.currentThread().name)
                        task.run()
                    }
                },
                uiExecutor = Executor { task ->
                    task.run()
                    done.countDown()
                },
                onStateChanged = {},
            )

            controller.append("2+2")
            controller.evaluate()

            assertTrue(done.await(5, TimeUnit.SECONDS), "Timeout attesa worker")
            assertEquals("4", controller.state.result)
            assertEquals("test-calc-worker", workerThreadRef.get())
            assertNotEquals(callerThread, workerThreadRef.get())
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun `errori chiari in italiano per divisione per zero, dominio ed esponente non intero`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

        controller.append("1/0")
        controller.evaluate()
        assertEquals("", controller.state.result)
        assertNotNull(controller.state.errorMessage)
        assertTrue(controller.state.errorMessage!!.contains("zero", ignoreCase = true))

        controller.clear()
        controller.append("(-1)!")
        controller.evaluate()
        assertNotNull(controller.state.errorMessage)
        assertTrue(controller.state.errorMessage!!.contains("fattoriale", ignoreCase = true))

        controller.clear()
        controller.append("√(-1)")
        controller.evaluate()
        assertNotNull(controller.state.errorMessage)
        assertTrue(controller.state.errorMessage!!.contains("dominio", ignoreCase = true))

        controller.clear()
        controller.append("2^(1/2)")
        controller.evaluate()
        assertEquals("≈1.414213562", controller.state.result)
        assertNull(controller.state.errorMessage)
    }

    @Test
    fun `clear annulla e ignora un risultato tardivo di un calcolo precedente`() {
        val pendingTasks = ArrayDeque<Runnable>()
        val controller = CalculatorController(
            workerExecutor = Executor { pendingTasks.addLast(it) },
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

        controller.append("2+2")
        controller.evaluate()
        assertTrue(controller.state.isCalculating)

        controller.clear()
        assertEquals("", controller.state.expression)
        assertEquals("", controller.state.result)
        assertFalse(controller.state.isCalculating)

        // Il task precedente termina dopo clear(): non deve sovrascrivere lo stato pulito.
        pendingTasks.removeFirst().run()
        assertEquals("", controller.state.expression)
        assertEquals("", controller.state.result)
        assertFalse(controller.state.isCalculating)
        assertEquals(null, controller.state.ans)
    }

    @Test
    fun `snapshot conserva espressione, risultato, modifica, Ans, M e modalita DEC o FRAZ`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )
        controller.append("1/3")
        controller.evaluate()
        controller.setMemory(ExactInteger.of(99))
        controller.toggleDisplayMode() // FRAZ
        controller.append("+2×5") // modifica espressione -> isEditing = true

        val restored = controller.snapshot().toUiState()
        assertEquals("1/3+2×5", restored.expression)
        assertEquals("1/3", restored.result)
        assertEquals(ExactNumber.of(1, 3), restored.lastExactResult)
        assertTrue(restored.isEditing)
        assertEquals(ExactNumber.of(1, 3), restored.ans)
        assertEquals(ExactInteger.of(99), restored.memory)
        assertEquals(DisplayMode.FRAZ, restored.displayMode)
    }

    @Test
    fun `cambio 10 e 34 cifre riformatta senza ricalcolare, rispetta copia e sopravvive allo snapshot`() {
        var workerExecutions = 0
        val clipboard = InMemoryClipboardGateway()
        val controller = CalculatorController(
            workerExecutor = Executor { task ->
                workerExecutions++
                task.run()
            },
            uiExecutor = directExecutor,
            clipboardGateway = clipboard,
            onStateChanged = {},
        )
        val expr = "(sin(10^100)^2 + cos(10^100)^2) × ln(e^3) " +
            "+ sqrt(99999999999999999999999999999999999999999999999999) " +
            "- cbrt(987654321098765432109876543210987654321) + 10!"
        controller.setMemory(ExactInteger.of(5))
        controller.replaceExpression(expr)
        controller.evaluate()

        assertEquals(1, workerExecutions)
        assertFalse(controller.state.showFullPrecision)
        assertEquals("≈1E+25", controller.state.result)
        val initialAns = controller.state.ans
        val initialMem = controller.state.memory
        val initialProv = controller.state.lastResult?.provenance

        controller.copyResult()
        assertEquals("1E+25", clipboard.lastWrittenText)

        // Passaggio a 34 cifre: nessun ricalcolo, Ans/M/provenienza invariati, copia estesa.
        controller.togglePrecisionMode()
        assertEquals(1, workerExecutions)
        assertTrue(controller.state.showFullPrecision)
        assertEquals("≈9.99999999999004132641385807247388E+24", controller.state.result)
        assertEquals(initialAns, controller.state.ans)
        assertEquals(initialMem, controller.state.memory)
        assertEquals(initialProv, controller.state.lastResult?.provenance)

        controller.copyResult()
        assertEquals("9.99999999999004132641385807247388E+24", clipboard.lastWrittenText)

        // Snapshot (rotazione) conserva showFullPrecision e risultato a 34 cifre.
        val restored = controller.snapshot().toUiState()
        assertTrue(restored.showFullPrecision)
        assertEquals("≈9.99999999999004132641385807247388E+24", restored.result)
    }

    @Test
    fun `errore trigonometrico strutturato conserva espressione e consente correzione e ricalcolo immediato`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )
        val invalidExpr = "sin(10^201) + cos(10^201) + ln(e^10) + sqrt(144) + 10!"
        controller.replaceExpression(invalidExpr)
        controller.evaluate()

        assertEquals("", controller.state.result)
        assertEquals(invalidExpr, controller.state.expression)
        assertTrue(controller.state.isEditing)
        val err = controller.state.errorMessage
        assertNotNull(err)
        assertTrue(err!!.contains("sin"), "Atteso nome funzione in: $err")
        assertTrue(err.contains("1E+201"), "Atteso valore argomento in: $err")
        assertTrue(err.contains("1e200"), "Atteso limite in: $err")

        // Correzione immediata dell'espressione con 10^100 + 1 e verifica a 10 e 34 cifre.
        controller.replaceExpression(invalidExpr.replace("10^201", "10^100 + 1"))
        controller.evaluate()
        assertNull(controller.state.errorMessage)
        assertEquals("≈3628820.83", controller.state.result)
        controller.togglePrecisionMode()
        assertEquals("≈3628820.829749237239883014099437954", controller.state.result)
    }

    @Test
    fun `RAD e DEG, memoria M+ M- MR MC, Ans, cronologia e backspace scientifico funzionano e sopravvivono allo snapshot`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

        // RAD -> DEG: sin(30) in DEG = 0.5 esatto
        controller.toggleAngleUnit()
        assertEquals(io.github.otrynosys.calcolatrice.kernel.AngleUnit.DEGREES, controller.state.angleUnit)
        controller.append("sin(30)")
        controller.evaluate()
        assertEquals("0.5", controller.state.result)
        assertEquals(ExactNumber.of(1, 2), controller.state.lastExactResult)

        // M+ (0 + 1/2 = 1/2), poi 1/3 -> M+ (1/2 + 1/3 = 5/6) esatto senza Double
        controller.memoryAdd()
        assertEquals(ExactNumber.of(1, 2), controller.state.memory)
        controller.clear()
        controller.append("1/3")
        controller.evaluate()
        controller.memoryAdd()
        assertEquals(ExactNumber.of(5, 6), controller.state.memory)

        // M- (5/6 - 1/3 = 1/2)
        controller.memorySubtract()
        assertEquals(ExactNumber.of(1, 2), controller.state.memory)

        // MR e Ans usati in una nuova espressione: M + Ans = 1/2 + 1/3 = 5/6
        controller.clear()
        controller.memoryRecall()
        controller.append("+")
        controller.insertAns()
        assertEquals("M+Ans", controller.state.expression)
        controller.evaluate()
        assertEquals(ExactNumber.of(5, 6), controller.state.lastExactResult)

        // Cronologia: 3 voci, la più recente è M+Ans
        assertEquals(3, controller.state.history.size)
        assertEquals("M+Ans", controller.state.history[0].expression)
        assertEquals("sin(30)", controller.state.history[2].expression)

        // Snapshot conserva angleUnit e history
        val restored = controller.snapshot().toUiState()
        assertEquals(io.github.otrynosys.calcolatrice.kernel.AngleUnit.DEGREES, restored.angleUnit)
        assertEquals(3, restored.history.size)
        assertEquals("sin(30)", restored.history[2].expression)

        // Ripristino dalla cronologia non valuta automaticamente e imposta isEditing = true
        controller.restoreFromHistory(controller.state.history[2])
        assertEquals("sin(30)", controller.state.expression)
        assertTrue(controller.state.isEditing)

        // MC azzera memoria; MR su memoria vuota non modifica l'espressione
        controller.memoryClear()
        assertNull(controller.state.memory)
        controller.memoryRecall()
        assertEquals("sin(30)", controller.state.expression)
        assertEquals("Memoria vuota.", controller.state.statusMessage)

        // Clear history
        controller.clearHistory()
        assertTrue(controller.state.history.isEmpty())

        // Smart backspace su funzioni scientifiche e Ans
        controller.clear()
        controller.append("asin(sqrt(Ans")
        controller.backspace()
        assertEquals("asin(sqrt(", controller.state.expression)
        controller.backspace()
        assertEquals("asin(", controller.state.expression)
        controller.backspace()
        assertEquals("", controller.state.expression)
    }

    @Test
    fun `procedimento usa snapshot ambiente originale, cambia livello senza ricalcolo e non altera stato`() {
        var workerRuns = 0
        val controller = CalculatorController(
            workerExecutor = Executor { task ->
                workerRuns++
                task.run()
            },
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

        // Calcolo in DEG con M = 2: sin(30) + M = 1/2 + 2 = 2.5 (esatto)
        controller.toggleAngleUnit() // DEG
        controller.setMemory(ExactInteger.of(2))
        controller.append("sin(30)+M")
        controller.evaluate()
        assertEquals(1, workerRuns)
        assertEquals("2.5", controller.state.result)

        val savedResult = controller.state.result
        val savedAns = controller.state.ans
        val savedHistory = controller.state.history

        // L'utente modifica RAD/DEG e M DOPO il calcolo: il procedimento deve usare lo snapshot originale!
        controller.toggleAngleUnit() // torna a RAD
        controller.setMemory(ExactInteger.of(999))
        val modifiedMemory = controller.state.memory
        val modifiedAngle = controller.state.angleUnit

        // Apertura Proced.: esegue 1 sola volta il tracciamento on-demand, senza alterare risultato/Ans/M/cronologia.
        controller.toggleProcedurePanel()
        assertEquals(2, workerRuns)
        assertTrue(controller.state.isProcedureVisible)
        val trace = controller.state.procedureTrace
        assertNotNull(trace)
        assertTrue(trace!!.steps.any { it.expression == "sin(30)" && it.resultText == "1/2" })
        assertTrue(trace.steps.any { it.expression == "M" && it.resultText == "2" })
        assertEquals(savedResult, controller.state.result)
        assertEquals(savedAns, controller.state.ans)
        assertEquals(modifiedMemory, controller.state.memory)
        assertEquals(modifiedAngle, controller.state.angleUnit)
        assertEquals(savedHistory, controller.state.history)

        // Cambio livello Essenziale -> Completo -> Tecnico: ZERO ricalcoli aggiuntivi!
        controller.setTraceLevel(io.github.otrynosys.calcolatrice.kernel.TraceLevel.COMPLETE)
        controller.setTraceLevel(io.github.otrynosys.calcolatrice.kernel.TraceLevel.TECHNICAL)
        assertEquals(2, workerRuns)
        assertEquals(io.github.otrynosys.calcolatrice.kernel.TraceLevel.TECHNICAL, controller.state.traceLevel)

        // Snapshot (rotazione) conserva traceLevel selezionato.
        val restored = controller.snapshot().toUiState()
        assertEquals(io.github.otrynosys.calcolatrice.kernel.TraceLevel.TECHNICAL, restored.traceLevel)
    }
}
