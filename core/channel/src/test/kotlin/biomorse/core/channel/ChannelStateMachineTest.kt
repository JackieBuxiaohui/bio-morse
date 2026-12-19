package biomorse.core.channel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelStateMachineTest {

    private val sm = ChannelStateMachine()

    @Test
    fun bootToListeningRequiresPermission() {
        assertEquals(ChannelState.BOOT, sm.state)
        assertFalse(sm.canSend())
        assertTrue(sm.onPermissionGranted())
        assertEquals(ChannelState.LISTENING, sm.state)
        assertTrue(sm.canSend())
        assertFalse(sm.onPermissionGranted())
    }

    @Test
    fun permissionDeniedFromBootEntersError() {
        assertTrue(sm.onPermissionDenied("没有权限"))
        assertEquals(ChannelState.ERROR, sm.state)
        assertEquals("没有权限", sm.errorMessage)
        assertFalse(sm.isInputEnabled)
        assertFalse(sm.isMicRequired)
    }

    @Test
    fun retryFromErrorReturnsToListening() {
        sm.onPermissionDenied("no mic")
        assertTrue(sm.onRetry())
        assertEquals(ChannelState.LISTENING, sm.state)
        assertNull(sm.errorMessage)
    }

    @Test
    fun signalMovesToListeningToDecodingAndBackOnFinalize() {
        sm.onPermissionGranted()
        assertTrue(sm.onSignalDetected())
        assertEquals(ChannelState.DECODING, sm.state)
        assertTrue(sm.isMicRequired)
        assertFalse(sm.isInputEnabled)
        // 重复信号不重复迁移
        assertFalse(sm.onSignalDetected())
        assertTrue(sm.onMessageFinalized())
        assertEquals(ChannelState.LISTENING, sm.state)
        assertTrue(sm.isInputEnabled)
    }

    @Test
    fun cannotSendWhileDecoding() {
        sm.onPermissionGranted()
        sm.onSignalDetected()
        assertEquals(ChannelState.DECODING, sm.state)
        assertFalse(sm.canSend())
        assertFalse(sm.requestSend())
        assertEquals(ChannelState.DECODING, sm.state)
        assertFalse(sm.isSending)
    }

    @Test
    fun sendLifecycleListeningToSendingToFinishingToListening() {
        sm.onPermissionGranted()
        assertTrue(sm.requestSend())
        assertEquals(ChannelState.SENDING, sm.state)
        assertTrue(sm.isSending)
        assertFalse(sm.canSend())
        assertFalse(sm.isMicRequired)
        assertFalse(sm.isInputEnabled)

        // 不能在 SENDING 中再次发送
        assertFalse(sm.requestSend())

        assertTrue(sm.onPlaybackFinished())
        assertEquals(ChannelState.FINISHING, sm.state)
        assertTrue(sm.isSending)
        assertFalse(sm.isMicRequired)

        assertTrue(sm.onTailFinished())
        assertEquals(ChannelState.LISTENING, sm.state)
        assertTrue(sm.canSend())
        assertTrue(sm.isMicRequired)
    }

    @Test
    fun errorFromAnyActiveStateStopsChannel() {
        sm.onPermissionGranted()
        sm.requestSend()
        assertTrue(sm.onError("播放失败"))
        assertEquals(ChannelState.ERROR, sm.state)
        assertEquals("播放失败", sm.errorMessage)
        assertFalse(sm.isMicRequired)
        assertFalse(sm.isInputEnabled)
        assertFalse(sm.requestSend())
    }

    @Test
    fun listenersReceiveTransitions() {
        val seen = mutableListOf<Pair<ChannelState, ChannelState>>()
        sm.addListener { old, new, _ -> seen += old to new }
        sm.onPermissionGranted()
        sm.requestSend()
        sm.onPlaybackFinished()
        assertEquals(
            listOf(
                ChannelState.BOOT to ChannelState.LISTENING,
                ChannelState.LISTENING to ChannelState.SENDING,
                ChannelState.SENDING to ChannelState.FINISHING,
            ),
            seen,
        )
    }
}