package com.trnzdeus.reed.book

import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 30: when a chapter's sync arrives while following at chapter level, the page glides instead of jumping. */
class SyncArrivesTest {
    @Test
    fun theFirstFarMoveAfterTheSyncArrivesGlides() {
        assertEquals(FollowMath.FarMove.GLIDE, FollowMath.farMove(justSynced = true))
    }

    @Test
    fun aSeekOrChapterJumpStillMovesAtOnce() {
        assertEquals(FollowMath.FarMove.JUMP, FollowMath.farMove(justSynced = false))
    }
}
