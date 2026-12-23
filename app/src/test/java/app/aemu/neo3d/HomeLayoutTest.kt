/* Neo 3D, 2026-12-22. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.neo3d

import app.aemu.AppPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

/** Existing installs migrate from the two old toggles to the single layout choice. */
class HomeLayoutTest {
    @Test fun legacyMigrationMatchesOldBehaviour() {
        // grid on (the old default) wins, whatever the 3D toggle said
        assertEquals(AppPrefs.LAYOUT_GRID, AppPrefs.layoutFromLegacy(newHome = true, library3d = false))
        assertEquals(AppPrefs.LAYOUT_GRID, AppPrefs.layoutFromLegacy(newHome = true, library3d = true))
        // classic + 3D toggle was the 3D carousel
        assertEquals(AppPrefs.LAYOUT_3D, AppPrefs.layoutFromLegacy(newHome = false, library3d = true))
        // classic without the toggle was the card list
        assertEquals(AppPrefs.LAYOUT_CLASSIC, AppPrefs.layoutFromLegacy(newHome = false, library3d = false))
    }
}
