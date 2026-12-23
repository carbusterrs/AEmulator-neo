/* Ignoring text sidecars in firmware packages, 2026-12-23. GPL-3.0. */
package app.aemu.importer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirmwareTextFilesTest {

    @Test fun recognisesTextSidecars() {
        assertTrue(FirmwareTextFiles.isTextFile("info.txt"))
        assertTrue(FirmwareTextFiles.isTextFile("README.TXT"))
        assertTrue(FirmwareTextFiles.isTextFile("firmware/readme.txt"))
        assertTrue(FirmwareTextFiles.isTextFile("firmware\\info.txt"))
    }

    @Test fun leavesFirmwareAlone() {
        assertFalse(FirmwareTextFiles.isTextFile("system.sin"))
        assertFalse(FirmwareTextFiles.isTextFile("X10i_2.3.ftf"))
        assertFalse(FirmwareTextFiles.isTextFile("boot.img"))
        assertFalse(FirmwareTextFiles.isTextFile("info.txt.zip"))
        assertFalse(FirmwareTextFiles.isTextFile("txt"))
    }

    @Test fun packageOfOnlyTextHasNoFirmware() {
        assertTrue(FirmwareTextFiles.onlyTextFiles(listOf("info.txt")))
        assertTrue(FirmwareTextFiles.onlyTextFiles(listOf("info.txt", "docs/readme.txt")))
        assertFalse(FirmwareTextFiles.onlyTextFiles(listOf("info.txt", "system.sin")))
        assertFalse(FirmwareTextFiles.onlyTextFiles(listOf("system.sin")))
        assertFalse(FirmwareTextFiles.onlyTextFiles(emptyList()))
    }
}
