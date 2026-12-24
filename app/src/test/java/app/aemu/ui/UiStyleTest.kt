/* App style choices, 2026-12-24. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.ui

import app.aemu.AppPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStyleTest {

    @Test fun styleValuesAreStable() {
        // stored in SharedPreferences ("app_style"): existing users keep their choice
        assertEquals(0, AppPrefs.STYLE_M3)
        assertEquals(1, AppPrefs.STYLE_HONEYCOMB)
        assertEquals(2, AppPrefs.STYLE_ONEAEMU)
    }

    @Test fun styleValuesAreDistinct() {
        val styles = setOf(AppPrefs.STYLE_M3, AppPrefs.STYLE_HONEYCOMB, AppPrefs.STYLE_ONEAEMU)
        assertTrue(styles.size == 3)
    }
}
