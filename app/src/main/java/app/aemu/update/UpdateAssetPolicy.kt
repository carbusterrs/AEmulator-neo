package app.aemu.update

/** Sunset modification, 2026-10-02: never cross-install distribution variants.
 * Modified for AEmulator Plus, 2026-10-04: single package, app.aemu.plus; no clone. GPL-3.0; see NOTICE.md.
 * Modified for AEmulator Neo, 2026-12-23: accept the Neo release asset names
 * (AEmulator-Neo-<version>.apk, e.g. the 0.2 release) as well as the older
 * package-suffixed names; the strict suffix rule made the updater skip the
 * 0.2 asset and report 0.1 as the latest release. */
object UpdateAssetPolicy {
    const val PACKAGE = "io.carbusterrs.aeneo"

    private val neoAsset = Regex("""(?i)^AEmulator-(Neo|Plus)-.+\.apk$""")

    fun matches(name: String, applicationId: String): Boolean =
        applicationId == PACKAGE &&
            (name.endsWith("-$PACKAGE.apk", ignoreCase = true) || neoAsset.matches(name))
}
