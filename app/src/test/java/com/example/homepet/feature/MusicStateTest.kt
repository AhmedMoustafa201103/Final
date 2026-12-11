package com.example.homepet.feature

import android.media.session.PlaybackState
import org.junit.Assert.*
import org.junit.Test

class MusicStateTest {
    @Test fun noSessionsIsNone() = assertEquals(MusicState.NONE, MusicState.combine(0, 0, 0))
    @Test fun anyPlayingWins() = assertEquals(MusicState.PLAYING, MusicState.combine(3, 1, 2))
    @Test fun pausedOnlyIsPaused() = assertEquals(MusicState.PAUSED, MusicState.combine(2, 0, 1))
    @Test fun idleSessionsAreStopped() = assertEquals(MusicState.STOPPED, MusicState.combine(1, 0, 0))

    @Test fun transitionalStatesCountAsPausedNeverStopped() {
        listOf(PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM).forEach { assertTrue(MusicState.isPausedLike(it)) }
        listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE, PlaybackState.STATE_ERROR)
            .forEach { assertFalse(MusicState.isPausedLike(it)) }
    }
}
