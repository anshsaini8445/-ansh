package com.example

import androidx.media3.common.PlaybackException
import com.example.helpers.HybridMediaEngineFactory
import com.example.helpers.SystemNavBarModeHelper
import com.example.helpers.SystemNavMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridUpgradeVerificationTest {

    @Test
    fun `system nav bar mode classifies 3 button 2 button and gesture navigation accurately`() {
        assertEquals(
            SystemNavMode.THREE_OR_TWO_BUTTON,
            SystemNavBarModeHelper.classifyNavMode(secureNavMode = 0)
        )
        assertEquals(
            SystemNavMode.THREE_OR_TWO_BUTTON,
            SystemNavBarModeHelper.classifyNavMode(secureNavMode = 1)
        )
        assertEquals(
            SystemNavMode.GESTURE,
            SystemNavBarModeHelper.classifyNavMode(secureNavMode = 2)
        )
        assertEquals(
            SystemNavMode.GESTURE,
            SystemNavBarModeHelper.classifyNavMode(secureNavMode = -1, miuiForceFsg = 1)
        )
        assertEquals(
            SystemNavMode.GESTURE,
            SystemNavBarModeHelper.classifyNavMode(secureNavMode = -1, samsungGesture = 1)
        )
        assertEquals(
            SystemNavMode.THREE_OR_TWO_BUTTON,
            SystemNavBarModeHelper.classifyNavMode(
                secureNavMode = -1,
                hasTappableBottomInset = true,
                hasNavBarBottomInset = true
            )
        )
        assertEquals(
            SystemNavMode.GESTURE,
            SystemNavBarModeHelper.classifyNavMode(
                secureNavMode = -1,
                hasTappableBottomInset = false,
                hasGestureBottomInset = true,
                hasNavBarBottomInset = true
            )
        )
        assertEquals(
            SystemNavMode.HARDWARE_KEYS_NONE,
            SystemNavBarModeHelper.classifyNavMode(
                secureNavMode = -1,
                hasTappableBottomInset = false,
                hasGestureBottomInset = false,
                hasNavBarBottomInset = false
            )
        )

        // 3-Button nav hides BOTH status + 3 navigation buttons whenever controls are hidden or locked
        assertFalse(
            SystemNavBarModeHelper.shouldShowSystemBarsInVideoPlayer(
                navMode = SystemNavMode.THREE_OR_TWO_BUTTON,
                controlsVisible = false,
                isScreenLocked = false
            )
        )
        assertFalse(
            SystemNavBarModeHelper.shouldShowSystemBarsInVideoPlayer(
                navMode = SystemNavMode.THREE_OR_TWO_BUTTON,
                controlsVisible = true,
                isScreenLocked = true
            )
        )
        assertTrue(
            SystemNavBarModeHelper.shouldShowSystemBarsInVideoPlayer(
                navMode = SystemNavMode.THREE_OR_TWO_BUTTON,
                controlsVisible = true,
                isScreenLocked = false
            )
        )
        assertFalse(
            SystemNavBarModeHelper.shouldShowSystemBarsInVideoPlayer(
                navMode = SystemNavMode.GESTURE,
                controlsVisible = true,
                isScreenLocked = false
            )
        )
    }

    @Test
    fun `hybrid media engine classifies software decoders 8k resolutions and decoder errors`() {
        assertTrue(HybridMediaEngineFactory.isSoftwareCodecName("c2.android.hevc.decoder"))
        assertTrue(HybridMediaEngineFactory.isSoftwareCodecName("OMX.google.vp9.decoder"))
        assertTrue(HybridMediaEngineFactory.isSoftwareCodecName("c2.mtk.hevc.decoder.sw.internal"))
        assertFalse(HybridMediaEngineFactory.isSoftwareCodecName("c2.mtk.hevc.decoder"))

        assertTrue(HybridMediaEngineFactory.isEightKOrHigher(7680, 4320))
        assertTrue(HybridMediaEngineFactory.isEightKOrHigher(4320, 7680))
        assertFalse(HybridMediaEngineFactory.isEightKOrHigher(3840, 2160))
        assertFalse(HybridMediaEngineFactory.isEightKOrHigher(1920, 1080))

        assertTrue(HybridMediaEngineFactory.isDecoderOrFormatError(PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES))
        assertTrue(HybridMediaEngineFactory.isDecoderOrFormatError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertTrue(HybridMediaEngineFactory.isDecoderOrFormatError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertFalse(HybridMediaEngineFactory.isDecoderOrFormatError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
    }
}
