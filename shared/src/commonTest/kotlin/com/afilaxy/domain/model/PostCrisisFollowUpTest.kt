package com.afilaxy.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostCrisisFollowUpTest {

    private val hour = 60L * 60 * 1000
    private val now = 1_000L * hour

    @Test
    fun `seleciona so pedidos sem resposta entre 60 min e 48 h, mais recente primeiro`() {
        val requests = listOf(
            Triple("recente-demais", now - 30 * 60 * 1000L, false),
            Triple("ok-2h", now - 2 * hour, false),
            Triple("ok-30h", now - 30 * hour, false),
            Triple("respondido", now - 3 * hour, true),
            Triple("velho", now - 49 * hour, false),
            Triple("sem-timestamp", 0L, false)
        )

        val pending = PostCrisisFollowUp.selectPending(requests, now)

        assertEquals(listOf("ok-2h", "ok-30h"), pending.map { it.emergencyId })
    }

    @Test
    fun `limites da janela sao inclusivos`() {
        val requests = listOf(
            Triple("60min", now - hour, false),
            Triple("48h", now - 48 * hour, false)
        )

        val pending = PostCrisisFollowUp.selectPending(requests, now)

        assertEquals(2, pending.size)
    }

    @Test
    fun `varios pedidos na mesma semana sao todos perguntados`() {
        val requests = (2..6).map { Triple("p$it", now - it * hour, false) }

        val pending = PostCrisisFollowUp.selectPending(requests, now)

        assertEquals(5, pending.size)
        assertTrue(pending.zipWithNext().all { (a, b) -> a.requestedAt >= b.requestedAt })
    }
}
