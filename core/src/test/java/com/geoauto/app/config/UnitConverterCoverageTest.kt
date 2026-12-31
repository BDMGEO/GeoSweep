package com.geoauto.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UnitConverterCoverageTest {

    @Test
    fun unsupportedSpeedUnitBranchesThrowIllegalStateException() {
        assertUnsupportedUnitBranch(
            unitToReassign = PhysicalUnit.KELVIN,
            temporaryDimension = Dimension.SPEED,
            validPeerUnit = PhysicalUnit.METERS_PER_SECOND,
            expectedMessage = "Unsupported speed unit"
        )
    }

    @Test
    fun unsupportedTemperatureUnitBranchesThrowIllegalStateException() {
        assertUnsupportedUnitBranch(
            unitToReassign = PhysicalUnit.METERS_PER_SECOND,
            temporaryDimension = Dimension.TEMPERATURE,
            validPeerUnit = PhysicalUnit.CELSIUS,
            expectedMessage = "Unsupported temperature unit"
        )
    }

    private fun assertUnsupportedUnitBranch(
        unitToReassign: PhysicalUnit,
        temporaryDimension: Dimension,
        validPeerUnit: PhysicalUnit,
        expectedMessage: String
    ) {
        val dimensionField = PhysicalUnit::class.java.getDeclaredField("dimension").apply {
            isAccessible = true
        }
        val originalDimension = dimensionField.get(unitToReassign)
        try {
            dimensionField.set(unitToReassign, temporaryDimension)

            val fromError = assertThrows(IllegalStateException::class.java) {
                UnitConverter.convert(1.0, unitToReassign, validPeerUnit)
            }
            assertEquals(expectedMessage, fromError.message)

            val toError = assertThrows(IllegalStateException::class.java) {
                UnitConverter.convert(1.0, validPeerUnit, unitToReassign)
            }
            assertEquals(expectedMessage, toError.message)
        } finally {
            dimensionField.set(unitToReassign, originalDimension)
        }
    }
}
