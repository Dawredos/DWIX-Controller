package com.dwixlabs.remotecontroller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandStatusLifecycleTest {

    @Test
    fun `all eight required command states exist with accurate terminal flags`() {
        val expected = setOf(
            "PENDING",
            "DELIVERED",
            "ACCEPTED",
            "EXECUTING",
            "COMPLETED",
            "FAILED",
            "CANCELLED",
            "EXPIRED",
        )
        assertEquals(expected, CommandStatus.entries.map { it.name }.toSet())

        assertFalse(CommandStatus.PENDING.isTerminal)
        assertFalse(CommandStatus.DELIVERED.isTerminal)
        assertFalse(CommandStatus.ACCEPTED.isTerminal)
        assertFalse(CommandStatus.EXECUTING.isTerminal)

        assertTrue(CommandStatus.COMPLETED.isTerminal)
        assertTrue(CommandStatus.FAILED.isTerminal)
        assertTrue(CommandStatus.CANCELLED.isTerminal)
        assertTrue(CommandStatus.EXPIRED.isTerminal)
    }
}
