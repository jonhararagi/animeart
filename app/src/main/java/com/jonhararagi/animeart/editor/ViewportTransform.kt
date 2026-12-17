package com.jonhararagi.animeart.editor

import androidx.compose.ui.geometry.Offset
import com.jonhararagi.animeart.document.Viewport

object ViewportTransform {
    fun screenToDocument(screen: Offset, viewport: Viewport, center: Offset): Offset {
        val local = screen - center - Offset(viewport.translationX, viewport.translationY)
        return Offset(local.x / viewport.scale + center.x, local.y / viewport.scale + center.y)
    }

    fun screenToDocument(
        screen: Offset,
        viewport: Viewport,
        center: Offset,
        documentWidth: Int,
        documentHeight: Int
    ): Offset {
        val centeredPoint = screenToDocument(screen, viewport, center)
        return Offset(
            centeredPoint.x - center.x + documentWidth / 2f,
            centeredPoint.y - center.y + documentHeight / 2f
        )
    }

    fun documentToScreen(document: Offset, viewport: Viewport, center: Offset): Offset {
        return (document - center) * viewport.scale + center + Offset(viewport.translationX, viewport.translationY)
    }

    fun documentToScreen(
        document: Offset,
        viewport: Viewport,
        center: Offset,
        documentWidth: Int,
        documentHeight: Int
    ): Offset {
        val centeredPoint = Offset(
            document.x - documentWidth / 2f + center.x,
            document.y - documentHeight / 2f + center.y
        )
        return documentToScreen(centeredPoint, viewport, center)
    }
}
