package com.spacetraveler.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DriveImportTest {
    @Test
    fun importShare() {
        assertEquals(RemoteDriveKind.SMB to "smb://nas", importDriveAddress("smb://nas"))
        assertEquals(RemoteDriveKind.SMB to "smb://nas:445", importDriveAddress("smb://nas:445/"))
        val expected = RemoteDriveKind.SMB to "smb://nas/视频/Family Movies"
        assertEquals(expected, importDriveAddress("\\\\nas\\视频\\Family Movies"))
        assertEquals(expected, importDriveAddress(" SMB://nas/视频/Family%20Movies "))
    }

    @Test
    fun importDav() {
        val expected = RemoteDriveKind.WEBDAV to "https://nas:5006/my%20dav"
        assertEquals(expected, importDriveAddress("webdavs://nas:5006/my dav"))
        assertEquals(expected, importDriveAddress("https://nas:5006/my%20dav"))
    }

    @Test
    fun rejectInvalidOrPrivateData() {
        for (text in listOf("smb://", "smb://a:b@nas/share", "https://nas/?key=x",
            "https://nas:99999", "file:///tmp", "hello", "https://nas\nhttps://nas2")) {
            assertNull(importDriveAddress(text))
        }
    }
}
