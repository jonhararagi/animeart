package com.jonhararagi.animeart

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jonhararagi.animeart.document.CanvasDocument
import com.jonhararagi.animeart.document.Layer
import com.jonhararagi.animeart.document.LayerContent
import com.jonhararagi.animeart.persistence.ProjectPersistence
import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeImageGarbageCollectionTest {
    @Test
    fun sharedImageIsKeptUntilTheLastProjectReferenceIsDeleted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = ProjectPersistence(context)
        val imageDirectory = File(context.filesDir, "kapiart/images")
        assertTrue(imageDirectory.mkdirs() || imageDirectory.isDirectory)

        val assetName = "shared-" + UUID.randomUUID() + ".png"
        val asset = File(imageDirectory, assetName)
        asset.writeBytes(byteArrayOf(1, 2, 3, 4))
        val relativePath = "images/" + assetName
        val document = CanvasDocument(
            layers = listOf(
                Layer(
                    name = "Imagen compartida",
                    content = LayerContent.Image(relativePath, width = 2, height = 2)
                )
            )
        )
        val createdIds = mutableListOf<String>()

        try {
            val first = repository.createProject("Proyecto A", document)
            createdIds += first.id
            val second = repository.createProject("Proyecto B", document)
            createdIds += second.id

            repository.deleteProject(first.id)
            assertTrue("The image must remain while another project references it.", asset.isFile)

            repository.deleteProject(second.id)
            assertFalse("The image must be removed after its last reference disappears.", asset.exists())
        } finally {
            createdIds.forEach { repository.deleteProject(it) }
            asset.delete()
        }
    }

    @Test
    fun unreadableProjectPreventsDestructiveAssetCleanup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = ProjectPersistence(context)
        val projectsDirectory = File(context.filesDir, "kapiart/projects")
        val imageDirectory = File(context.filesDir, "kapiart/images")
        assertTrue(projectsDirectory.mkdirs() || projectsDirectory.isDirectory)
        assertTrue(imageDirectory.mkdirs() || imageDirectory.isDirectory)

        val corruptProject = File(projectsDirectory, "cleanup-guard-" + UUID.randomUUID() + ".json")
        val unreferencedAsset = File(imageDirectory, "cleanup-guard-" + UUID.randomUUID() + ".png")
        corruptProject.writeText("{ broken json")
        unreferencedAsset.writeBytes(byteArrayOf(1, 2, 3))

        try {
            assertTrue(
                "Cleanup must stop when any project cannot be inspected.",
                repository.cleanupOrphanedImages() == 0
            )
            assertTrue("Unreferenced image is retained while project references are uncertain.", unreferencedAsset.exists())
        } finally {
            corruptProject.delete()
            repository.cleanupOrphanedImages()
            unreferencedAsset.delete()
        }
    }
}
