package io.github.otrynosys.calcolatrice.ui

import androidx.lifecycle.SavedStateHandle
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

/**
 * Verifica la conservazione dello stato attraverso [CalculatorViewModel] e [SavedStateHandle]
 * (rotazione, cambio configurazione e ricreazione del processo).
 */
class CalculatorViewModelTest {

    private val directExecutor = Executor { it.run() }

    @Test
    fun `rotazione con espressione non ancora calcolata conserva l'espressione`() {
        val handle = SavedStateHandle()
        val storage = InMemoryDisplayModeStorage()

        val vmBefore = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        vmBefore.append("12×3+4")
        assertEquals("12×3+4", vmBefore.uiState.value.expression)
        assertTrue(vmBefore.uiState.value.isEditing)

        val vmAfter = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        assertEquals("12×3+4", vmAfter.uiState.value.expression)
        assertEquals("", vmAfter.uiState.value.result)
        assertTrue(vmAfter.uiState.value.isEditing)
    }

    @Test
    fun `rotazione con risultato gia calcolato conserva risultato, Ans e consente cambio DEC FRAZ`() {
        val handle = SavedStateHandle()
        val storage = InMemoryDisplayModeStorage()

        val vmBefore = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        vmBefore.append("22/7")
        vmBefore.evaluate()
        assertEquals("≈3.1428571429", vmBefore.uiState.value.result)
        assertFalse(vmBefore.uiState.value.isEditing)

        val vmAfter = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        assertEquals("22/7", vmAfter.uiState.value.expression)
        assertEquals("≈3.1428571429", vmAfter.uiState.value.result)
        assertEquals(ExactNumber.of(22, 7), vmAfter.uiState.value.lastExactResult)
        assertEquals(ExactNumber.of(22, 7), vmAfter.uiState.value.ans)
        assertFalse(vmAfter.uiState.value.isEditing)

        vmAfter.toggleDisplayMode()
        assertEquals(DisplayMode.FRAZ, vmAfter.uiState.value.displayMode)
        assertEquals("22/7", vmAfter.uiState.value.result)
    }

    @Test
    fun `rotazione durante modifica di espressione conserva isEditing, Ans, memoria M e modalita`() {
        val handle = SavedStateHandle()
        val storage = InMemoryDisplayModeStorage()

        val vmBefore = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        vmBefore.append("1/3")
        vmBefore.evaluate()
        vmBefore.setMemory(ExactNumber.of(5, 8))
        vmBefore.toggleDisplayMode() // FRAZ
        vmBefore.append("+2")

        val vmAfter = CalculatorViewModel(
            savedStateHandle = handle,
            displayModeStorage = storage,
            workerExecutor = directExecutor,
            uiExecutor = directExecutor,
        )
        assertEquals("1/3+2", vmAfter.uiState.value.expression)
        assertEquals("1/3", vmAfter.uiState.value.result)
        assertTrue(vmAfter.uiState.value.isEditing)
        assertEquals(ExactNumber.of(1, 3), vmAfter.uiState.value.ans)
        assertEquals(ExactNumber.of(5, 8), vmAfter.uiState.value.memory)
        assertEquals(DisplayMode.FRAZ, vmAfter.uiState.value.displayMode)
    }
}
