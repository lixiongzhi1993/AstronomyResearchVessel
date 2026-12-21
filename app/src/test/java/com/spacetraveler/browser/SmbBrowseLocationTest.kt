package com.spacetraveler.browser

import org.junit.Assert.*
import org.junit.Test

class SmbBrowseLocationTest {
    private val host = RemoteDrive("id", RemoteDriveKind.SMB, "NAS", "smb://nas:445")

    @Test fun hostRootAndShareNavigation() {
        assertTrue(host.browseLocation("/").listingShares)
        val folder = host.browseLocation("/家庭 共享/视频/旅行")
        assertEquals("smb://nas:445/家庭 共享", folder.drive.endpoint)
        assertEquals("/视频/旅行", folder.path)
        assertEquals("/", host.browseLocation("/家庭 共享").path)
        assertTrue(host.browseLocation(parentRemotePath("/家庭 共享")!!).listingShares)
    }

    @Test fun fixedRootsKeepTheirOwnPaths() {
        for (drive in listOf(host.copy(endpoint = "smb://nas/share/movies"),
            host.copy(kind = RemoteDriveKind.WEBDAV, endpoint = "https://nas"))) {
            assertFalse(drive.browseLocation("/").listingShares)
            assertEquals(BrowseLocation(drive, "/2026"), drive.browseLocation("/2026"))
        }
    }
}
