package cz.fotometr.app.domain.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class FreeTierPolicyTest {

    @Test
    fun freeUserAllowsFirstApartmentAndBlocksSecond() {
        assertEquals(
            FreeTierPolicy.AccessDecision.Allowed,
            FreeTierPolicy.canCreateApartment(isPro = false, currentApartmentCount = 0)
        )
        assertEquals(
            FreeTierPolicy.AccessDecision.RequiresPro(FreeTierPolicy.PaywallTrigger.APARTMENT_LIMIT),
            FreeTierPolicy.canCreateApartment(isPro = false, currentApartmentCount = 1)
        )
    }

    @Test
    fun freeUserAllowsUpToThreeRoomsAndBlocksFourth() {
        for (count in 0..2) {
            assertEquals(
                FreeTierPolicy.AccessDecision.Allowed,
                FreeTierPolicy.canAddRoom(isPro = false, totalRoomCountAcrossAllApartments = count)
            )
        }
        assertEquals(
            FreeTierPolicy.AccessDecision.RequiresPro(FreeTierPolicy.PaywallTrigger.ROOM_LIMIT),
            FreeTierPolicy.canAddRoom(isPro = false, totalRoomCountAcrossAllApartments = 3)
        )
    }

    @Test
    fun freeUserAllowsOneExportAndBlocksSecond() {
        assertEquals(
            FreeTierPolicy.AccessDecision.Allowed,
            FreeTierPolicy.canExport(isPro = false, completedFreeExports = 0)
        )
        assertEquals(
            1,
            FreeTierPolicy.remainingFreeExports(isPro = false, completedFreeExports = 0)
        )
        assertEquals(
            FreeTierPolicy.AccessDecision.RequiresPro(FreeTierPolicy.PaywallTrigger.EXPORT_LIMIT),
            FreeTierPolicy.canExport(isPro = false, completedFreeExports = 1)
        )
        assertEquals(
            0,
            FreeTierPolicy.remainingFreeExports(isPro = false, completedFreeExports = 1)
        )
    }

    @Test
    fun proUserHasNoLimits() {
        assertEquals(
            FreeTierPolicy.AccessDecision.Allowed,
            FreeTierPolicy.canCreateApartment(isPro = true, currentApartmentCount = 50)
        )
        assertEquals(
            FreeTierPolicy.AccessDecision.Allowed,
            FreeTierPolicy.canAddRoom(isPro = true, totalRoomCountAcrossAllApartments = 200)
        )
        assertEquals(
            FreeTierPolicy.AccessDecision.Allowed,
            FreeTierPolicy.canExport(isPro = true, completedFreeExports = 100)
        )
    }
}
