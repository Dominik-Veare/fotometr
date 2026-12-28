package cz.fotometr.app.domain.geometry

import cz.fotometr.app.domain.model.DisplayUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LengthInputTest {

    private val wall = 100..30_000

    @Test
    fun sameWallCanBeTypedInAnyUnit() {
        for (unit in DisplayUnit.entries) {
            for (text in listOf("3,45", "3.45", "3450", "3,45 m", "345cm", "3450 mm")) {
                assertEquals("$text in $unit", 3450, LengthInput.parse(text, unit, wall))
            }
        }
        assertEquals(3450, LengthInput.parse("345", DisplayUnit.METERS, wall))
        assertEquals(3450, LengthInput.parse("345", DisplayUnit.CENTIMETERS, wall))
        assertEquals("Working in mm is taken literally", 345, LengthInput.parse("345", DisplayUnit.MILLIMETERS, wall))
    }

    @Test
    fun smallNumbersNeverCrashAndUseTheWorkingUnitFirst() {
        assertEquals(4000, LengthInput.parse("4", DisplayUnit.METERS, wall))
        assertEquals(4000, LengthInput.parse("4", DisplayUnit.CENTIMETERS, wall))
        assertEquals(900, LengthInput.parse("90", DisplayUnit.METERS, 0..4000))
        assertEquals(0, LengthInput.parse("0", DisplayUnit.METERS, 0..4000))
    }

    @Test
    fun unusableTextIsRejected() {
        for (text in listOf("", " ", ",", "abc", "3,4,5", "-3", "0", "99999999", "50 m")) {
            assertNull(text, LengthInput.parse(text, DisplayUnit.METERS, wall))
        }
    }

    @Test
    fun formattedValueReadsBackExactly() {
        for (unit in DisplayUnit.entries) {
            for (mm in listOf(100, 345, 1970, 3450, 3457, 12_005, 30_000)) {
                assertEquals("$mm in $unit", mm, LengthInput.parse(LengthInput.format(mm, unit), unit, wall))
            }
        }
        assertEquals("3,45", LengthInput.format(3450, DisplayUnit.METERS))
        assertEquals("3,457", LengthInput.format(3457, DisplayUnit.METERS))
        assertEquals("345,7", LengthInput.format(3457, DisplayUnit.CENTIMETERS))
    }
}
