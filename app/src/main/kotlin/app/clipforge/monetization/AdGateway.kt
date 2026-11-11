package app.clipforge.monetization

/**
 * Optional monetisation boundary. ClipForge ships with [NoAds]: there is no ad SDK, no ad ID and no network access.
 * A future AdMob integration implements this interface in its own module/flavor; it must only ever be consulted on
 * the Home / Projects screens, NEVER during editing and NEVER before, during or after an export. No credentials are
 * included anywhere in this repository.
 */
interface AdGateway {
    val enabled: Boolean
    /** Surfaces where an ad slot may be shown. The editor and export screens are deliberately absent. */
    enum class Slot { HOME_BANNER, PROJECTS_BANNER }
    fun isSlotAllowed(slot: Slot): Boolean
}

object NoAds : AdGateway {
    override val enabled = false
    override fun isSlotAllowed(slot: AdGateway.Slot) = false
}
