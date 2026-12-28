package cz.fotometr.app.domain.export

import org.junit.Assert.assertEquals
import org.junit.Test

class PlanScaleTest {

    @Test
    fun requestedScaleIsKeptWhenTheDrawingFits() {
        assertEquals(50, PlanScale.denominator(4000.0, 3000.0, 450f, 420f, requested = 50))
        assertEquals(100, PlanScale.denominator(4000.0, 3000.0, 450f, 420f, requested = 100))
    }

    @Test
    fun tooLargeDrawingGetsTheNextScaleThatFits() {
        // 12 m at 1 : 50 needs 680 pt, at 1 : 75 only 454 pt
        assertEquals(75, PlanScale.denominator(12000.0, 6000.0, 460f, 420f, requested = 50))
        assertEquals(100, PlanScale.denominator(12000.0, 6000.0, 450f, 420f, requested = 50))
    }

    @Test
    fun automaticScaleUsesThePaperWell() {
        assertEquals(25, PlanScale.denominator(4000.0, 3000.0, 460f, 420f))
        assertEquals(700, PlanScale.denominator(100_000.0, 1000.0, 450f, 420f))
    }
}
