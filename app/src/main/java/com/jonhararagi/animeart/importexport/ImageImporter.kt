package com.jonhararagi.animeart.importexport

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class LocalImageAsset(
    val relativePath: String,
    val displayName: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val byteCount: Long
)

/**
 * Copies user-selected images into KapiArt's private storage.
 * Projects store only a validated relative path, never a temporary provider URI.
 */
class ImageImporter(private val context: Context) {
    private val imageDirectory = File(context.filesDir, "kapiart/images")

    fun importIntoPrivateStorage(uri: Uri): LocalImageAsset {
        val mimeType = normalizedMimeType(context.contentResolver.getType(uri), uri)
            ?: throw IllegalArgumentException("Elegí una imagen PNG, JPEG o WebP.")

        if (!imageDirectory.exists() && !imageDirectory.mkdirs()) {
            throw IllegalStateException("No se pudo preparar el almacenamiento local de imágenes.")
        }

        val extension = MIME_EXTENSIONS.getValue(mimeType)
        val id = UUID.randomUUID().toString()
        val finalName = "$id.$extension"
        val tempFile = File(imageDirectory, "$finalName.part")
        val finalFile = File(imageDirectory, finalName)
        var byteCount = 0L

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Android no pudo leer la imagen seleccionada.")
            input.use { source ->
                FileOutputStream(tempFile).use { destination ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        byteCount += read
                        require(byteCount <= MAX_IMAGE_BYTES) {
                            "La imagen supera el límite de 25 MB."
                        }
                        destination.write(buffer, 0, read)
                    }
                    destination.fd.sync()
                }
            }

            require(byteCount > 0) { "El archivo seleccionado está vacío." }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            require(
                width in 1..MAX_IMAGE_SIDE &&
                    height in 1..MAX_IMAGE_SIDE &&
                    width.toLong() * height.toLong() <= MAX_IMAGE_PIXELS
            ) {
                "La imagen debe tener como máximo 8192 px por lado y 40 megapíxeles."
            }

            check(tempFile.renameTo(finalFile)) {
                "No se pudo guardar la imagen dentro de KapiArt."
            }
            return LocalImageAsset(
                relativePath = "images/$finalName",
                displayName = displayName(uri, finalName),
                mimeType = mimeType,
                width = width,
                height = height,
                byteCount = byteCount
            )
        } catch (error: Exception) {
            tempFile.delete()
            finalFile.delete()
            throw error
        }
    }

    fun resolvePrivateFile(relativePath: String): File? {
        if (!relativePath.startsWith("images/") || relativePath.contains("..") ||
            relativePath.contains('\\') || relativePath.startsWith('/')
        ) return null
        val file = File(context.filesDir, "kapiart/$relativePath").canonicalFile
        val root = imageDirectory.canonicalFile
        return file.takeIf { it.parentFile == root && it.isFile }
    }

    fun decodeBitmap(
        relativePath: String,
        maxDecodedPixels: Long = MAX_DECODE_PIXELS
    ): Bitmap? {
        val file = resolvePrivateFile(relativePath) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxDecodedPixels)
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    }

    private fun calculateSampleSize(width: Int, height: Int, maxDecodedPixels: Long): Int {
        var sample = 1
        val pixelBudget = maxDecodedPixels.coerceIn(1L, MAX_DECODE_PIXELS)
        while (
            width / sample > MAX_DECODE_SIDE ||
            height / sample > MAX_DECODE_SIDE ||
            (width.toLong() / sample) * (height.toLong() / sample) > pixelBudget
        ) {
            sample *= 2
        }
        return sample
    }

    private fun displayName(uri: Uri, fallback: String): String {
        val name = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.take(100)
            ?.takeIf { it.isNotBlank() }
            ?: fallback
        return name.substringBeforeLast('.', name).ifBlank { "Imagen" }
    }

    private fun normalizedMimeType(mime: String?, uri: Uri): String? {
        val normalized = mime?.substringBefore(';')?.trim()?.lowercase()
        if (normalized in MIME_EXTENSIONS) return normalized
        val extension = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()
        return when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> null
        }
    }

    private companion object {
        const val MAX_IMAGE_BYTES = 25L * 1024 * 1024
        const val MAX_IMAGE_SIDE = 8192
        const val MAX_IMAGE_PIXELS = 40_000_000L
        const val MAX_DECODE_SIDE = 3072
        const val MAX_DECODE_PIXELS = 8_000_000L
        val MIME_EXTENSIONS = mapOf(
            "image/jpeg" to "jpg",
            "image/png" to "png",
            "image/webp" to "webp"
        )
    }
}
