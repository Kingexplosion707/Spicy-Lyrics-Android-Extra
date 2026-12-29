package com.tx24.spicyplayer.shade

import com.tx24.spicyplayer.ui.settings.FrameLimit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadeCoverTest {
    @After fun away() = ShadeCover.at(0f)

    @Test fun `it covers once it's all the way down, and not before`() {
        ShadeCover.at(0.2f)
        assertTrue(ShadeCover.moves)
        assertFalse(ShadeCover.covers)
        ShadeCover.at(0.99f)
        assertFalse(ShadeCover.covers)
        ShadeCover.at(1f)
        assertTrue(ShadeCover.covers)
        assertFalse(ShadeCover.moves)
        ShadeCover.at(0f)
        assertFalse(ShadeCover.covers)
        assertFalse(ShadeCover.moves)
    }

    @Test fun `a bounce doesn't wake what's behind it, a pull back up does`() {
        val told = ArrayList<Boolean>()
        val listener = { told += ShadeCover.covers }
        ShadeCover.listen(listener)
        for (p in listOf(0.4f, 0.8f, 1.02f, 1.05f, 0.985f, 1.003f, 1f)) ShadeCover.at(p)
        assertEquals(listOf(false, true), told)
        ShadeCover.at(0.9f)
        assertEquals(listOf(false, true, false), told)
        ShadeCover.forget(listener)
        ShadeCover.at(0f)
        assertEquals(3, told.size)
    }

    @Test fun `what's behind it slows down, and never speeds up`() {
        val usual = FrameLimit.Usual.stepNs
        assertEquals(usual, ShadeCover.step(usual))
        assertEquals(0L, ShadeCover.step(0L))
        ShadeCover.at(0.5f)
        assertEquals(FrameLimit.Saver.stepNs, ShadeCover.step(usual))
        assertEquals(40_000_000L, ShadeCover.step(40_000_000L))
        ShadeCover.at(1f)
        assertTrue(ShadeCover.step(usual) > 100_000_000L)
    }
}
