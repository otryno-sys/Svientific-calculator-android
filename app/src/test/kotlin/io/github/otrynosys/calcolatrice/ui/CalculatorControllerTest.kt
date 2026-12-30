package io.github.otrynosys.calcolatrice.ui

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
    fun `inserimento tasti, backspace e clear aggiornano lo stato`() {
        val controller = CalculatorController(
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
            onStateChanged = {},
        )

        controller.append("1")
        controller.append("/")
        controller.append("3")
        controller.append("+")
        controller.append("1")
        controller.append("/")
        controller.append("6")
        assertEquals("1/3+1/6", controller.state.expression)

        controller.evaluate()
        assertEquals("= 1/2", controller.state.result)
        assertNull(controller.state.errorMessage)
        assertFalse(controller.state.isCalculating)

        controller.append(" mod ")
        controller.backspace()
        assertEquals("1/3+1/6", controller.state.expression)

        controller.append("abs(")
        controller.backspace()
        assertEquals("1/3+1/6", controller.state.expression)

        controller.clear()
        assertEquals(CalculatorUiState(), controller.state)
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
            assertEquals("= 4", controller.state.result)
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
        controller.append("2^(1/2)")
        controller.evaluate()
        assertNotNull(controller.state.errorMessage)
        assertTrue(controller.state.errorMessage!!.contains("non ancora supportato", ignoreCase = true))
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
        assertEquals(CalculatorUiState(), controller.state)

        // Il task precedente termina dopo clear(): non deve sovrascrivere lo stato pulito.
        pendingTasks.removeFirst().run()
        assertEquals(CalculatorUiState(), controller.state)
    }
}
