package com.jonhararagi.animeart

import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.jonhararagi.animeart.importexport.ImageImporter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class NativeImageImporterTest {
    @Test
    fun selectedPngIsCopiedIntoPrivateStorageAndCanBeDecoded() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fixtureDirectory = File(context.filesDir, "kapiart/test-imports")
        assertTrue(fixtureDirectory.mkdirs() || fixtureDirectory.isDirectory)
        val fixture = File(fixtureDirectory, "native-import-fixture.png")
        val bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        fixture.outputStream().use { output ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
        bitmap.recycle()

        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            fixture
        )
        val importer = ImageImporter(context)
        var importedPath: String? = null

        try {
            val asset = importer.importIntoPrivateStorage(uri)
            importedPath = asset.relativePath

            assertEquals("image/png", asset.mimeType)
            assertEquals(64, asset.width)
            assertEquals(32, asset.height)
            assertTrue(asset.byteCount > 0)

            val privateFile = importer.resolvePrivateFile(asset.relativePath)
            assertNotNull(privateFile)
            assertTrue(privateFile!!.isFile)
            assertTrue(privateFile.absolutePath.startsWith(File(context.filesDir, "kapiart/images").canonicalPath))

            val decoded = importer.decodeBitmap(asset.relativePath)
            assertNotNull(decoded)
            assertEquals(64, decoded?.width)
            assertEquals(32, decoded?.height)
            decoded?.recycle()

            assertNull(importer.resolvePrivateFile("images/../../shared_prefs/unsafe.xml"))
        } finally {
            importedPath?.let { importer.resolvePrivateFile(it)?.delete() }
            fixture.delete()
        }
    }
}
