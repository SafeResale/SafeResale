package com.saferesale.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleDisplayTest {
    private fun summary(count: Int, amount: Double) = challanSummary(
        mapOf("status" to "available", "count" to count, "pending_amount" to amount)
    )

    @Test fun showsOutstandingCountAndAmount() {
        assertTrue(summary(2, 900.0).startsWith("2 pending challans"))
        assertTrue(summary(2, 900.0).endsWith("\u20b9900"))
        assertTrue(summary(1, 500.0).startsWith("1 pending challan "))
        assertTrue(summary(0, 0.0).startsWith("No pending challans"))
    }

    @Test fun missingDataDoesNotImplyClearance() {
        val unavailable = "Challan details unavailable"
        assertEquals(unavailable, challanSummary(null))
        assertEquals(unavailable, challanSummary(mapOf("status" to "available", "count" to 0)))
        assertEquals(unavailable, challanSummary(mapOf("status" to "unavailable", "count" to 0, "pending_amount" to 0)))
        assertEquals("Unavailable", vehicleValidity(false, null))
        assertEquals("Unavailable", vehicleValidity(null, "01-Jan-2027"))
        assertEquals("Expired 11-Nov-2013", vehicleValidity(false, "11-Nov-2013"))
    }
}
