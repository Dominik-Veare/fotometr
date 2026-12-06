package cz.fotometr.app.domain.billing

/**
 * Pure Kotlin freemium policy (Variant A):
 * - Free tier: 1 apartment, up to 3 rooms total, 1 free export (PDF or DXF).
 *   Before exporting, users can freely edit/delete/re-measure rooms if their first try fails.
 * - One-time Pro unlock (`fotometr_pro_unlock`): unlimited apartments, rooms, and exports forever.
 */
object FreeTierPolicy {
    const val PRODUCT_ID_PRO_UNLOCK = "fotometr_pro_unlock"

    const val MAX_FREE_APARTMENTS = 1
    const val MAX_FREE_ROOMS_TOTAL = 3
    const val MAX_FREE_EXPORTS = 1

    enum class PaywallTrigger {
        APARTMENT_LIMIT,
        ROOM_LIMIT,
        EXPORT_LIMIT,
        MANUAL_UPGRADE
    }

    sealed interface AccessDecision {
        data object Allowed : AccessDecision
        data class RequiresPro(val trigger: PaywallTrigger) : AccessDecision
    }

    fun canCreateApartment(isPro: Boolean, currentApartmentCount: Int): AccessDecision {
        if (isPro || currentApartmentCount < MAX_FREE_APARTMENTS) {
            return AccessDecision.Allowed
        }
        return AccessDecision.RequiresPro(PaywallTrigger.APARTMENT_LIMIT)
    }

    fun canAddRoom(isPro: Boolean, totalRoomCountAcrossAllApartments: Int): AccessDecision {
        if (isPro || totalRoomCountAcrossAllApartments < MAX_FREE_ROOMS_TOTAL) {
            return AccessDecision.Allowed
        }
        return AccessDecision.RequiresPro(PaywallTrigger.ROOM_LIMIT)
    }

    fun canExport(isPro: Boolean, completedFreeExports: Int): AccessDecision {
        if (isPro || completedFreeExports < MAX_FREE_EXPORTS) {
            return AccessDecision.Allowed
        }
        return AccessDecision.RequiresPro(PaywallTrigger.EXPORT_LIMIT)
    }

    fun remainingFreeExports(isPro: Boolean, completedFreeExports: Int): Int {
        if (isPro) return Int.MAX_VALUE
        return (MAX_FREE_EXPORTS - completedFreeExports).coerceAtLeast(0)
    }
}
