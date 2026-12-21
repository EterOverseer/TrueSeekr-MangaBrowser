package com.example

import com.example.browser.RecentlyClosedTabsHistory
import com.example.browser.TabGroupManager
import com.example.browser.TabStripDropAction
import com.example.browser.TabWorkspaceState
import com.example.data.db.TabEntity
import com.example.data.db.TabGroupEntity
import com.example.manga.DetectedImageType
import com.example.manga.ImageInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabAndReFixEnhancementUnitTest {

    @Test
    fun closingTabGroupUngroupsTabsWithoutDeletingThem() {
        val group = TabGroupEntity(id = 10L, title = "Manga", position = 0)
        val t1 = TabEntity(id = 1L, url = "https://a.test", title = "A", position = 0, groupId = 10L)
        val t2 = TabEntity(id = 2L, url = "https://b.test", title = "B", position = 1, groupId = 10L)
        val t3 = TabEntity(id = 3L, url = "https://c.test", title = "C", position = 2, groupId = null)

        val (updated, closedIds) = TabGroupManager.closeGroup(
            TabWorkspaceState(tabs = listOf(t1, t2, t3), groups = listOf(group)),
            groupId = 10L,
        )

        assertTrue(closedIds.isEmpty())
        assertTrue(updated.groups.isEmpty())
        assertEquals(3, updated.tabs.size)
        assertTrue(updated.tabs.all { it.groupId == null })
    }

    @Test
    fun dragReorderPreservesGroupIntegrityAndOrder() {
        val g1 = TabGroupEntity(id = 100L, title = "Group1", position = 0)
        val t1 = TabEntity(id = 1L, url = "https://1.test", title = "1", position = 0, groupId = 100L)
        val t2 = TabEntity(id = 2L, url = "https://2.test", title = "2", position = 1, groupId = 100L)
        val t3 = TabEntity(id = 3L, url = "https://3.test", title = "3", position = 2, groupId = null)

        val moved = TabGroupManager.applyStripDrop(
            state = TabWorkspaceState(tabs = listOf(t1, t2, t3), groups = listOf(g1)),
            draggedTabId = 3L,
            action = TabStripDropAction.DropOntoGroup(targetGroupId = 100L),
        )

        assertEquals(1, moved.groups.size)
        assertEquals(100L, moved.tabs.first { it.id == 3L }.groupId)
        assertEquals(3, moved.tabs.count { it.groupId == 100L })
        assertEquals(listOf(1L, 2L, 3L), moved.tabs.filter { it.groupId == 100L }.sortedBy { it.position }.map { it.id })
    }

    @Test
    fun recentlyClosedTabsHistorySupportsLifoSkipInvalidAndRoundTrip() {
        val clamped = RecentlyClosedTabsHistory(maxSize = 3)
        assertEquals(RecentlyClosedTabsHistory.MIN_SIZE, clamped.maxSize)

        val history = RecentlyClosedTabsHistory(maxSize = 5)
        assertFalse(history.record("about:blank", "Blank"))
        assertFalse(history.record("trueseekr://home", "Home"))
        assertTrue(history.record("https://one.test", "One", previousGroupId = 7L, previousPosition = 0))
        assertTrue(history.record("https://two.test", "Two", isDesktopMode = true, previousPosition = 1))
        assertTrue(history.record("https://three.test", "Three", previousPosition = 2))
        assertTrue(history.record("https://four.test", "Four", previousPosition = 3))
        assertTrue(history.record("https://five.test", "Five", previousPosition = 4))
        assertTrue(history.record("https://six.test", "Six", previousPosition = 5))

        assertEquals(5, history.size())
        val encoded = history.encode()
        val restored = RecentlyClosedTabsHistory(maxSize = 5)
        restored.restoreFromEncoded(encoded)

        assertEquals("https://six.test", restored.popMostRecent()?.url)
        assertEquals("https://five.test", restored.popMostRecent()?.url)
        assertEquals("https://four.test", restored.popMostRecent()?.url)
        assertEquals("https://three.test", restored.popMostRecent()?.url)
        val desktop = restored.popMostRecent()
        assertEquals("https://two.test", desktop?.url)
        assertTrue(desktop?.isDesktopMode == true)
        assertNull(restored.popMostRecent())
    }

    @Test
    fun imageInspectorDetectsAllRequiredFormatsAndExtensions() {
        val bmp = byteArrayOf('B'.code.toByte(), 'M'.code.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 54, 0, 0, 0)
        val tiffLe = byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 42, 0, 8, 0, 0, 0)
        val tiffBe = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8)
        val heic = byteArrayOf(0, 0, 0, 24) + "ftypheic".toByteArray() + ByteArray(8)
        val avif = byteArrayOf(0, 0, 0, 24) + "ftypavif".toByteArray() + ByteArray(8)

        assertEquals(DetectedImageType.BMP, ImageInspector.detectType(bmp))
        assertEquals(DetectedImageType.TIFF, ImageInspector.detectType(tiffLe))
        assertEquals(DetectedImageType.TIFF, ImageInspector.detectType(tiffBe))
        assertEquals(DetectedImageType.HEIC, ImageInspector.detectType(heic))
        assertEquals(DetectedImageType.AVIF, ImageInspector.detectType(avif))

        listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff", "avif", "heic", "heif").forEach { ext ->
            assertTrue("Expected supported extension: $ext", ImageInspector.isSupportedImageExtension(ext))
        }
        assertFalse(ImageInspector.isSupportedImageExtension("pdf"))
        assertTrue(ImageInspector.isSupportedImageMime("image/heic"))
        assertTrue(ImageInspector.isSupportedImageMime("image/tiff"))
        assertFalse(ImageInspector.isSupportedImageMime("application/pdf"))
    }
}
