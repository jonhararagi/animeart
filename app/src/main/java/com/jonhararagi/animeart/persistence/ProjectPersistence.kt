package com.jonhararagi.animeart.persistence

import android.content.Context
import android.util.AtomicFile
import com.jonhararagi.animeart.document.*
import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class LocalProjectSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val width: Int,
    val height: Int,
    val isReadable: Boolean = true
)

sealed interface RecoveryResult {
    data object Missing : RecoveryResult
    data class Loaded(val document: CanvasDocument) : RecoveryResult
    data object Failed : RecoveryResult
}

/**
 * Local-only project persistence.
 *
 * The recovery preference remains for backwards compatibility. The project library uses one
 * atomic JSON file per project under the app's private files directory.
 */
class ProjectPersistence(private val context: Context) {
    private val prefs = context.getSharedPreferences("animeart_recovery", Context.MODE_PRIVATE)
    private val projectsDirectory = File(context.filesDir, "kapiart/projects")

    fun createProject(name: String, document: CanvasDocument): LocalProjectSummary {
        require(listProjects().size < MAX_PROJECTS) { "La biblioteca admite hasta 40 proyectos. Borrá uno antes de crear otro." }
        val id = java.util.UUID.randomUUID().toString()
        saveProject(id, name, document)
        return listProjects().first { it.id == id }
    }

    fun saveProject(projectId: String, name: String, document: CanvasDocument) {
        requireValidProjectId(projectId)
        require(
            document.width in 1..8192 &&
                document.height in 1..8192 &&
                document.width.toLong() * document.height.toLong() <= MAX_DOCUMENT_PIXELS &&
                document.layers.isNotEmpty()
        ) { "Las dimensiones o las capas del documento no son válidas." }
        val safeName = name.trim().take(80).ifBlank { "Diseño sin título" }
        if (!projectsDirectory.exists() && !projectsDirectory.mkdirs()) {
            throw IllegalStateException("No se pudo crear la biblioteca local de KapiArt.")
        }

        val payload = encodeDocument(projectId, document, safeName).toString().toByteArray(Charsets.UTF_8)
        require(payload.size <= MAX_PROJECT_BYTES) {
            "El proyecto supera el límite local de 2,5 MB. Reducí su contenido antes de guardarlo."
        }
        val atomicFile = AtomicFile(projectFile(projectId))
        val output = atomicFile.startWrite()
        try {
            output.write(payload)
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            atomicFile.failWrite(output)
            throw error
        }
    }

    fun loadProject(projectId: String): RecoveryResult {
        return try {
            requireValidProjectId(projectId)
            val file = projectFile(projectId)
            if (!file.exists()) return RecoveryResult.Missing
            val raw = AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            RecoveryResult.Loaded(loadDocumentUnsafe(raw))
        } catch (_: Exception) {
            RecoveryResult.Failed
        }
    }

    fun listProjects(): List<LocalProjectSummary> {
        val files = projectsDirectory.listFiles()?.filter { it.isFile && it.extension == "json" }.orEmpty()
        return files.map { file ->
            val fallbackId = file.nameWithoutExtension
            try {
                requireValidProjectId(fallbackId)
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val id = root.getString("projectId")
                requireValidProjectId(id)
                if (id != fallbackId) throw JSONException("Project identity does not match its file")
                LocalProjectSummary(
                    id = id,
                    name = root.optString("name", "Diseño sin título").ifBlank { "Diseño sin título" },
                    updatedAt = root.optLong("timestamp", file.lastModified()),
                    width = root.optInt("width", 0),
                    height = root.optInt("height", 0),
                    isReadable = root.optJSONArray("layers")?.length()?.let { it > 0 } == true
                )
            } catch (_: Exception) {
                LocalProjectSummary(
                    id = fallbackId,
                    name = "Proyecto no legible",
                    updatedAt = file.lastModified(),
                    width = 0,
                    height = 0,
                    isReadable = false
                )
            }
        }.sortedByDescending { it.updatedAt }
    }

    fun duplicateProject(projectId: String): LocalProjectSummary? {
        val source = listProjects().firstOrNull { it.id == projectId && it.isReadable } ?: return null
        val document = (loadProject(projectId) as? RecoveryResult.Loaded)?.document ?: return null
        return createProject("${source.name} (copia)", document)
    }

    fun deleteProject(projectId: String) {
        requireValidProjectId(projectId)
        AtomicFile(projectFile(projectId)).delete()
        cleanupOrphanedImages()
    }

    /**
     * Removes imported images only when no remaining readable project references them.
     * If any project file is malformed, cleanup is skipped to avoid deleting data that
     * an unreadable project might still need.
     *
     * The caller must run this operation on an IO dispatcher.
     */
    fun cleanupOrphanedImages(): Int {
        val imageDirectory = File(context.filesDir, "kapiart/images").canonicalFile
        if (!imageDirectory.exists()) return 0
        val projectFiles = projectsDirectory.listFiles()
            ?.filter { it.isFile && it.extension == "json" }
            .orEmpty()
        val referencedImages = mutableSetOf<String>()

        fun collectImageReferences(root: JSONObject): Boolean {
            val layers = root.optJSONArray("layers") ?: return false
            for (index in 0 until layers.length()) {
                val layer = runCatching { layers.getJSONObject(index) }.getOrNull() ?: return false
                if (layer.optString("contentType") != "image") continue
                val relativePath = layer.optString("contentValue")
                if (
                    !relativePath.startsWith("images/") ||
                    relativePath.contains("..") ||
                    relativePath.contains('\\') ||
                    relativePath.startsWith('/')
                ) return false
                referencedImages += relativePath
            }
            return true
        }

        for (projectFile in projectFiles) {
            val root = runCatching { JSONObject(projectFile.readText(Charsets.UTF_8)) }
                .getOrElse { return 0 }
            if (!collectImageReferences(root)) return 0
        }

        // The previous WebView editor used the recovery preference. Protect its image
        // references until the recovery document is explicitly migrated or discarded.
        val legacyRecoveryRaw = runCatching { prefs.getString("project", null) }
            .getOrElse { return 0 }
        if (!legacyRecoveryRaw.isNullOrBlank()) {
            val legacyRecovery = runCatching { JSONObject(legacyRecoveryRaw) }.getOrElse { return 0 }
            if (!collectImageReferences(legacyRecovery)) return 0
        }

        var removed = 0
        val imageFiles = imageDirectory.listFiles()?.filter { it.isFile }.orEmpty()
        for (imageFile in imageFiles) {
            val canonicalFile = runCatching { imageFile.canonicalFile }.getOrNull() ?: continue
            if (canonicalFile.parentFile != imageDirectory) continue
            val relativePath = "images/" + canonicalFile.name
            if (relativePath !in referencedImages && canonicalFile.delete()) removed++
        }
        return removed
    }

    fun save(projectId: String, document: CanvasDocument) {
        prefs.edit().putString("project", encodeDocument(projectId, document).toString()).apply()
    }

    fun loadDocument(): RecoveryResult {
        val raw = try {
            prefs.getString("project", null)
        } catch (_: Exception) {
            return RecoveryResult.Failed
        } ?: return RecoveryResult.Missing

        return try {
            RecoveryResult.Loaded(loadDocumentUnsafe(raw))
        } catch (_: Exception) {
            // Preserve the original recovery payload on every parse or storage failure.
            RecoveryResult.Failed
        }
    }

    fun loadRecovery(): JSONObject? = prefs.getString("project", null)?.let(::JSONObject)
    fun clearRecovery() { prefs.edit().remove("project").apply() }

    private fun projectFile(projectId: String): File = File(projectsDirectory, "$projectId.json")

    private fun requireValidProjectId(projectId: String) {
        require(PROJECT_ID_PATTERN.matches(projectId)) { "Identificador de proyecto no válido." }
    }

    private fun encodeDocument(
        projectId: String,
        document: CanvasDocument,
        name: String? = null
    ): JSONObject {
        val layers = JSONArray().apply {
            document.layers.forEach { layer ->
                val strokes = JSONArray()
                (layer.content as? LayerContent.Drawing)?.strokes?.forEach { stroke ->
                    val points = JSONArray()
                    stroke.points.forEach { point ->
                        points.put(JSONObject()
                            .put("x", point.x)
                            .put("y", point.y)
                            .put("pressure", point.pressure)
                            .put("timestamp", point.timestamp))
                    }
                    strokes.put(JSONObject()
                        .put("id", stroke.id)
                        .put("color", stroke.colorArgb)
                        .put("size", stroke.size)
                        .put("opacity", stroke.opacity)
                        .put("tool", stroke.tool.name)
                        .put("points", points))
                }
                put(JSONObject()
                    .put("id", layer.id)
                    .put("name", layer.name)
                    .put("visible", layer.visible)
                    .put("locked", layer.locked)
                    .put("opacity", layer.opacity)
                    .put("blendMode", layer.blendMode.name)
                    .put("contentType", contentType(layer.content))
                    .put("imageWidth", (layer.content as? LayerContent.Image)?.width ?: 0)
                    .put("imageHeight", (layer.content as? LayerContent.Image)?.height ?: 0)
                    .put("contentValue", contentValue(layer.content))
                    .put("transform", JSONObject()
                        .put("translationX", layer.transform.translationX)
                        .put("translationY", layer.transform.translationY)
                        .put("scale", layer.transform.scale)
                        .put("rotation", layer.transform.rotation))
                    .put("strokes", strokes))
            }
        }
        val metadata = JSONObject().apply {
            document.metadata.forEach { (key, value) -> put(key, value) }
        }
        return JSONObject()
            .put("projectId", projectId)
            .put("name", name)
            .put("timestamp", System.currentTimeMillis())
            .put("width", document.width)
            .put("height", document.height)
            .put("metadata", metadata)
            .put("layers", layers)
    }

    private fun loadDocumentUnsafe(raw: String): CanvasDocument {
        val root = JSONObject(raw)
        val width = root.getInt("width")
        val height = root.getInt("height")
        if (
            width !in 1..8192 ||
            height !in 1..8192 ||
            width.toLong() * height.toLong() > MAX_DOCUMENT_PIXELS
        ) throw JSONException("Invalid document dimensions")
        val layersJson = root.optJSONArray("layers") ?: throw JSONException("Missing document layers")
        if (layersJson.length() == 0) throw JSONException("Document has no layers")
        val layers = buildList {
            for (i in 0 until layersJson.length()) {
                val layerJson = layersJson.getJSONObject(i)
                val strokesJson = layerJson.optJSONArray("strokes")
                    ?: throw JSONException("Missing layer strokes")
                val strokes = buildList {
                    for (j in 0 until strokesJson.length()) {
                        val strokeJson = strokesJson.getJSONObject(j)
                        val pointsJson = strokeJson.optJSONArray("points")
                            ?: throw JSONException("Missing stroke points")
                        val points = buildList {
                            for (k in 0 until pointsJson.length()) {
                                val point = pointsJson.getJSONObject(k)
                                add(
                                    StrokePoint(
                                        point.getDouble("x").toFloat(),
                                        point.getDouble("y").toFloat(),
                                        point.optDouble("pressure", 1.0).toFloat(),
                                        point.optLong("timestamp")
                                    )
                                )
                            }
                        }
                        add(
                            Stroke(
                                id = strokeJson.getString("id"),
                                points = points,
                                colorArgb = strokeJson.optLong("color", 0xFF111111),
                                size = strokeJson.optDouble("size", 12.0).toFloat(),
                                opacity = strokeJson.optDouble("opacity", 1.0).toFloat(),
                                tool = runCatching {
                                    StrokeTool.valueOf(strokeJson.optString("tool", "BRUSH"))
                                }.getOrDefault(StrokeTool.BRUSH)
                            )
                        )
                    }
                }
                val layerContent = layerJson.readContent()
                val transform = layerJson.optJSONObject("transform")?.let {
                    Transform(
                        translationX = it.optDouble("translationX", 0.0).toFloat(),
                        translationY = it.optDouble("translationY", 0.0).toFloat(),
                        scale = it.optDouble("scale", 1.0).toFloat(),
                        rotation = it.optDouble("rotation", 0.0).toFloat()
                    )
                } ?: Transform()
                add(
                    Layer(
                        id = layerJson.getString("id"),
                        name = layerJson.getString("name"),
                        visible = layerJson.optBoolean("visible", true),
                        locked = layerJson.optBoolean("locked", false),
                        opacity = layerJson.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                        transform = transform,
                        blendMode = runCatching {
                            BlendMode.valueOf(layerJson.optString("blendMode", "NORMAL"))
                        }.getOrDefault(BlendMode.NORMAL),
                        content = layerContent ?: LayerContent.Drawing(strokes)
                    )
                )
            }
        }
        val metadataJson = root.optJSONObject("metadata")
        val metadata = buildMap {
            if (metadataJson != null) {
                val keys = metadataJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, metadataJson.optString(key, ""))
                }
            }
        }
        return CanvasDocument(width, height, layers, metadata)
    }

    private companion object {
        const val MAX_PROJECTS = 40
        const val MAX_PROJECT_BYTES = 2_500_000
        const val MAX_DOCUMENT_PIXELS = 40_000_000L
        val PROJECT_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
    }
}

private fun contentType(content: LayerContent): String = when (content) {
    LayerContent.Empty -> "empty"
    is LayerContent.Drawing -> "drawing"
    is LayerContent.Image -> "image"
    is LayerContent.Reference -> "reference"
    is LayerContent.Text -> "text"
    is LayerContent.Shape -> "shape"
}

private fun contentValue(content: LayerContent): String = when (content) {
    LayerContent.Empty -> ""
    is LayerContent.Drawing -> ""
    is LayerContent.Image -> content.uri
    is LayerContent.Reference -> content.uri
    is LayerContent.Text -> content.value
    is LayerContent.Shape -> content.type
}

private fun JSONObject.readContent(): LayerContent? {
    val type = optString("contentType", "drawing")
    val value = if (has("contentValue") && !isNull("contentValue")) getString("contentValue") else null
    return when (type) {
        "empty" -> LayerContent.Empty
        "image" -> LayerContent.Image(
            uri = value ?: throw JSONException("Image layer is missing its value"),
            width = optInt("imageWidth", 0),
            height = optInt("imageHeight", 0)
        )
        "reference" -> LayerContent.Reference(value ?: throw JSONException("Reference layer is missing its value"))
        "text" -> LayerContent.Text(value ?: throw JSONException("Text layer is missing its value"))
        "shape" -> LayerContent.Shape(value ?: throw JSONException("Shape layer is missing its value"))
        "drawing" -> null
        else -> throw JSONException("Unsupported layer content type")
    }
}
