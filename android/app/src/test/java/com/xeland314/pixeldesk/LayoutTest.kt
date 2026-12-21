package com.xeland314.pixeldesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test fun phone() = assertEquals(Layout(6, 180, 400), Layout.fit(1080, 2400))

    @Test fun alwaysCoversTheScreen() {
        for ((w, h) in listOf(720 to 1280, 1080 to 1920, 1440 to 3120, 2400 to 1080, 1812 to 2176, 320 to 240)) {
            val l = Layout.fit(w, h)
            assertTrue("$w×$h", l.w * l.scale >= w && l.h * l.scale >= h)
        }
    }
}
