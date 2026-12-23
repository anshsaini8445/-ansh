package com.example

import android.content.Context
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.helpers.CompanionBreed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Hybrid Player", appName)
    }

    @Test
    fun `mainActivity launches without crash and displays saved 3D fluffy puppy and teddy mascots in Me tab`() {
        val fluffyMascots = CompanionBreed.FLUFFY_CASSETTE_MASCOTS
        assertTrue(fluffyMascots.size >= 10)
        assertTrue(CompanionBreed.entries.size >= 20)
        assertTrue(fluffyMascots.any { it.isTeddyBear && it.cassetteLabel == "HONEY TEDDY 3D" })
        assertTrue(fluffyMascots.any { !it.isTeddyBear && it.cassetteLabel == "PUPPY 3D DJ" })
        assertEquals(fluffyMascots.size, fluffyMascots.map { it.cassetteLabel }.distinct().size)

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_me").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("me_toolkit_lazy_list")
            .performScrollToNode(hasTestTag("me_saved_mascots_section"))
        composeTestRule.onNodeWithTag("me_saved_mascots_section").assertExists()
    }

    @Test
    fun `live square QR generator encodes Sync Party and Hybrid Share payloads and decodes 100 percent via QrBarcodeDecoderHelper`() {
        val payloads = listOf(
            "HMP1|192.168.43.1|49321|49322|7842|Samsung_Galaxy",
            "HYBRIDSHARE|Samsung SM-A515F|192.168.43.1|49218"
        )
        for (payload in payloads) {
            val matrix = com.example.helpers.WifiDirectTransferEngine.generateLiveQrMatrix(payload)
            val rows = matrix.size
            assertTrue("QR matrix must be non-empty square", rows >= 21)
            val quiet = 4
            val scale = 8
            val totalModules = rows + quiet * 2
            val imgSize = totalModules * scale
            val yPlane = ByteArray(imgSize * imgSize) { 255.toByte() }

            for (r in 0 until rows) {
                for (c in 0 until rows) {
                    val lum = if (matrix[r][c]) 12.toByte() else 250.toByte()
                    val startY = (r + quiet) * scale
                    val startX = (c + quiet) * scale
                    for (dy in 0 until scale) {
                        for (dx in 0 until scale) {
                            yPlane[(startY + dy) * imgSize + (startX + dx)] = lum
                        }
                    }
                }
            }

            val decoded = com.example.helpers.QrBarcodeDecoderHelper.decodeYPlaneBytes(
                yBytes = yPlane,
                width = imgSize,
                height = imgSize,
                rowStride = imgSize
            )
            assertEquals(payload, decoded)
        }
    }

    @Test
    fun `permanentDeleteHelper hides deleted items instantaneously in memory and unhides on restore`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testItem = com.example.data.model.MediaItem(
            id = "test_instant_del_991",
            title = "Instant_Delete_Test_Clip",
            artist = "Hybrid Studio",
            duration = 95_000L,
            size = 4_096_000L,
            path = "/storage/emulated/0/Download/instant_delete_test_991.mp4",
            isVideo = true
        )

        com.example.helpers.PermanentDeleteHelper.hideItemsImmediatelyInMemory(listOf(testItem))
        assertTrue(
            "Item should be hidden immediately in 0ms",
            com.example.helpers.PermanentDeleteHelper.isHiddenByTrash(context, testItem.id, testItem.path)
        )

        com.example.helpers.PermanentDeleteHelper.unhideItemsInMemory(listOf(testItem))
        org.junit.Assert.assertFalse(
            "Item should unhide immediately after restore",
            com.example.helpers.PermanentDeleteHelper.isHiddenByTrash(context, testItem.id, testItem.path)
        )

        com.example.helpers.PermanentDeleteHelper.moveBatchToRecycleBin(context, listOf(testItem))
        assertTrue(
            "Item moved to Recycle Bin must stay hidden",
            com.example.helpers.PermanentDeleteHelper.isHiddenByTrash(context, testItem.id, testItem.path)
        )

        com.example.helpers.PermanentDeleteHelper.restoreFromRecycleBin(context, testItem.id)
        org.junit.Assert.assertFalse(
            "Restored item from Recycle Bin must unhide immediately",
            com.example.helpers.PermanentDeleteHelper.isHiddenByTrash(context, testItem.id, testItem.path)
        )
    }

    @Test
    fun `mediaNotificationHelper persists snapshot across restarts and clears activeSession on cancel`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.helpers.MediaNotificationHelper.saveSnapshot(
            context = context,
            mediaId = "track_42",
            title = "Midnight Beat",
            subtitle = "Hybrid Artist",
            mediaPath = "/storage/emulated/0/Music/midnight_beat.mp3",
            isVideo = false,
            isPlaying = true,
            positionMs = 45_000L,
            durationMs = 210_000L,
            playbackSpeed = 1.25f,
            isShuffle = true,
            repeatMode = 2,
            isFavorite = true,
            activeSession = true
        )

        val snap = com.example.helpers.MediaNotificationHelper.loadSnapshot(context)
        assertEquals("track_42", snap?.mediaId)
        assertEquals("Midnight Beat", snap?.title)
        assertEquals(45_000L, snap?.positionMs)
        assertTrue(snap?.isShuffle == true)
        assertEquals(2, snap?.repeatMode)
        assertTrue(com.example.helpers.MediaNotificationHelper.hasActiveSessionSnapshot(context))

        com.example.helpers.MediaNotificationHelper.cancelNotification(context)
        org.junit.Assert.assertFalse(
            "Explicit Stop/Cancel must mark snapshot inactive",
            com.example.helpers.MediaNotificationHelper.hasActiveSessionSnapshot(context)
        )
    }

    @Test
    fun `qrBarcodeDecoder decodes rotated and inverted QR frames cleanly`() {
        val payload = "HYBRIDSHARE|GalaxyA54|192.168.43.1|49218|140"
        val matrix = com.example.helpers.WifiDirectTransferEngine.generateLiveQrMatrix(payload)
        val rows = matrix.size
        val quiet = 4
        val scale = 6
        val imgSize = (rows + quiet * 2) * scale
        val y180 = ByteArray(imgSize * imgSize) { 245.toByte() }
        for (r in 0 until rows) {
            for (c in 0 until rows) {
                val lum = if (matrix[r][c]) 10.toByte() else 245.toByte()
                val startY = (r + quiet) * scale
                val startX = (c + quiet) * scale
                for (dy in 0 until scale) {
                    for (dx in 0 until scale) {
                        val idx = (startY + dy) * imgSize + (startX + dx)
                        y180[y180.size - 1 - idx] = lum
                    }
                }
            }
        }
        val decoded = com.example.helpers.QrBarcodeDecoderHelper.decodeYPlaneBytes(
            yBytes = y180,
            width = imgSize,
            height = imgSize,
            rowStride = imgSize,
            tryRotated90 = true
        )
        assertEquals(payload, decoded)
    }
}

