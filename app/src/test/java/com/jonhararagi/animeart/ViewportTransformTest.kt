package com.jonhararagi.animeart

import androidx.compose.ui.geometry.Offset
import com.jonhararagi.animeart.document.Viewport
import com.jonhararagi.animeart.editor.ViewportTransform
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportTransformTest {
    @Test
    fun documentCoordinatesRoundTripForNonSquareCanvasAndZoom() {
        val center = Offset(180f, 320f)
        val viewport = Viewport(scale = 0.42f, translationX = 17f, translationY = -23f)
        val source = Offset(220f, 140f)

        val screen = ViewportTransform.documentToScreen(
            source,
            viewport,
            center,
            documentWidth = 640,
            documentHeight = 480
        )
        val restored = ViewportTransform.screenToDocument(
            screen,
            viewport,
            center,
            documentWidth = 640,
            documentHeight = 480
        )

        assertEquals(source.x, restored.x, 0.001f)
        assertEquals(source.y, restored.y, 0.001f)
    }
}
