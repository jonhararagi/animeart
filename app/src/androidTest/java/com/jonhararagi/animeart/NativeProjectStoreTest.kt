package com.jonhararagi.animeart

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.jonhararagi.animeart.document.BlendMode
import com.jonhararagi.animeart.document.CanvasDocument
import com.jonhararagi.animeart.document.Layer
import com.jonhararagi.animeart.document.LayerContent
import com.jonhararagi.animeart.document.Stroke
import com.jonhararagi.animeart.document.StrokePoint
import com.jonhararagi.animeart.persistence.ProjectPersistence
import com.jonhararagi.animeart.persistence.RecoveryResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeProjectStoreTest {
    @Test
    fun multipleProjectsRoundTripDrawingAndMetadataAndCanBeDuplicatedAndDeleted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = ProjectPersistence(context)
        val source = CanvasDocument(
            width = 640,
            height = 480,
            layers = listOf(
                Layer(
                    name = "Boceto",
                    blendMode = BlendMode.MULTIPLY,
                    content = LayerContent.Drawing(
                        listOf(
                            Stroke(
                                points = listOf(
                                    StrokePoint(12f, 18f, 0.8f, 100L),
                                    StrokePoint(40f, 52f, 1f, 120L)
                                )
                            )
                        )
                    )
                )
            ),
            metadata = mapOf("origin" to "native-library-test")
        )
        val createdIds = mutableListOf<String>()

        try {
            val first = repository.createProject("Primer lienzo", source)
            createdIds += first.id
            val second = repository.createProject("Segundo lienzo", CanvasDocument(320, 320))
            createdIds += second.id

            assertEquals(2, repository.listProjects().count { it.id in createdIds })
            assertTrue(first.isReadable)

            val loaded = repository.loadProject(first.id) as RecoveryResult.Loaded
            assertEquals(source, loaded.document)

            val copy = repository.duplicateProject(first.id)
            assertNotNull(copy)
            assertEquals("Primer lienzo (copia)", copy?.name)
            assertTrue(copy?.id != first.id)
            if (copy != null) createdIds += copy.id

            repository.deleteProject(second.id)
            assertTrue(repository.listProjects().none { it.id == second.id })
        } finally {
            createdIds.forEach { repository.deleteProject(it) }
        }
    }
}
