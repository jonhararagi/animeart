package com.jonhararagi.animeart

import com.jonhararagi.animeart.document.CanvasDocument
import com.jonhararagi.animeart.document.LayerContent
import com.jonhararagi.animeart.editor.DrawingEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingEditorImageLayerTest {
    @Test
    fun importedImageAddsAnEditableImageAndSeparatePaintLayerWithUndoRedo() {
        val original = CanvasDocument(width = 640, height = 480)
        val editor = DrawingEditor()
        editor.replaceDocument(original)

        editor.addImageLayer(
            relativePath = "images/sample.png",
            displayName = "sample",
            imageWidth = 1200,
            imageHeight = 800
        )

        val withImage = editor.state.document
        assertEquals(3, withImage.layers.size)
        val image = withImage.layers[1]
        assertTrue(image.content is LayerContent.Image)
        assertEquals("images/sample.png", (image.content as LayerContent.Image).uri)
        assertEquals(1200, (image.content as LayerContent.Image).width)
        assertEquals(800, (image.content as LayerContent.Image).height)
        assertEquals(0.48f, image.transform.scale, 0.001f)
        assertEquals(-280f, image.transform.translationX, 0.001f)
        assertEquals(-160f, image.transform.translationY, 0.001f)

        val paintLayer = withImage.layers[2]
        assertTrue(paintLayer.content is LayerContent.Drawing)
        assertEquals(paintLayer.id, editor.state.selectedLayerId)
        assertTrue(editor.canUndo())

        editor.undo()
        assertEquals(original, editor.state.document)

        editor.redo()
        assertEquals(withImage, editor.state.document)
        assertEquals(paintLayer.id, editor.state.selectedLayerId)
    }
}
