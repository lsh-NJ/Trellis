package dev.trellis.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

/** 滚动条「指针 → 进度」的换算要和滑块的摆放公式互逆，否则拖起来会偏半个滑块。 */
class ChatScrollbarSeekTest {
    @Test
    fun thumbCenterMapsBackToTheSameProgress() {
        val track = 1000f
        val size = 0.2f
        // progress 0.5：滑块顶 = 0.5*(1-0.2)=0.4，中心 = 0.4+0.1=0.5
        var seeked: Float? = null
        seekScrollbar(500f, track, size) { seeked = it }
        assertEquals(0.5f, seeked!!, 0.0005f)
    }

    @Test
    fun edgesClampInsteadOfGoingNegative() {
        var top: Float? = null
        var bottom: Float? = null
        seekScrollbar(0f, 1000f, 0.2f) { top = it }
        seekScrollbar(1000f, 1000f, 0.2f) { bottom = it }
        assertEquals(0f, top!!, 0.0005f)
        assertEquals(1f, bottom!!, 0.0005f)
    }

    @Test
    fun aFullyVisibleAreaIsNotScrollable() {
        var called = false
        seekScrollbar(500f, 1000f, 1f) { called = true }
        assertEquals(false, called)
    }
}
