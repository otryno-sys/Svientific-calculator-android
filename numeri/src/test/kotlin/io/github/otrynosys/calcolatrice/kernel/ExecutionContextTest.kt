package io.github.otrynosys.calcolatrice.kernel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ExecutionContextTest {

    @Test
    fun `cancellazione cooperativa viene rilevata al checkpoint`() {
        val token = CancellationToken()
        val ctx = ExecutionContext(cancellation = token)
        assertNull(ctx.checkpoint())
        token.cancel()
        assertEquals(MathError.Cancelled, ctx.checkpoint())
    }

    @Test
    fun `timeout rilevato con orologio simulato`() {
        var nowNanos = 1_000_000L
        val clock = MonotonicClock { nowNanos }
        val budget = ComputationBudget(timeoutMillis = 50)
        val ctx = ExecutionContext(budget = budget, clock = clock)

        nowNanos += 50_000_000L // esattamente al limite
        assertNull(ctx.checkpoint())

        nowNanos += 1L // oltre il limite
        assertEquals(MathError.TimeoutExceeded(50), ctx.checkpoint())
    }

    @Test
    fun `limiti token e nodi AST contati separatamente per esecuzione`() {
        val budget = ComputationBudget(maxTokens = 2, maxAstNodes = 2)
        val ctx = ExecutionContext(budget = budget)

        assertNull(ctx.registerToken(0))
        assertNull(ctx.registerToken(1))
        assertEquals(
            MathError.BudgetExceeded(BudgetResource.TOKENS, 2L, 2),
            ctx.registerToken(2),
        )

        assertNull(ctx.registerAstNode(0))
        assertNull(ctx.registerAstNode(1))
        assertEquals(
            MathError.BudgetExceeded(BudgetResource.AST_NODES, 2L, 3),
            ctx.registerAstNode(3),
        )
    }
}
