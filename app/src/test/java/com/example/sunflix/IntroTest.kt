package com.example.sunflix

import com.example.sunflix.ui.IntroTiming
import org.junit.Assert.*
import org.junit.Test

class IntroTest {
    @Test fun `wartet auf ruhige Bilder aber nie zu lange`() {
        assertFalse(IntroTiming.ready(100f, 50)); assertTrue(IntroTiming.ready(300f, 6)); assertFalse(IntroTiming.ready(1500f, 2)); assertTrue(IntroTiming.ready(1900f, 0))
        assertEquals(0, IntroTiming.calm(5, 80f)); assertEquals(6, IntroTiming.calm(5, 16.7f))
        assertEquals(34f, IntroTiming.step(400f), 0f)
    }
}
