package com.jonhararagi.animeart.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jonhararagi.animeart.importexport.ImageImporter

import androidx.compose.ui.graphics.CompositingStrategy
import com.jonhararagi.animeart.document.*
import com.jonhararagi.animeart.editor.DrawingEditor
import com.jonhararagi.animeart.editor.LayerTransformMath
import com.jonhararagi.animeart.editor.ViewportTransform
import com.jonhararagi.animeart.persistence.ProjectPersistence
import com.jonhararagi.animeart.touch.TouchCalibrationProfile
import com.jonhararagi.animeart.touch.TouchCalibrationRepository
import kotlin.math.max
import kotlin.math.min

private fun showEditorToast(
    context: android.content.Context,
    message: String,
    duration: Int = Toast.LENGTH_SHORT
) {
    // Toast creation itself must happen on a Looper thread, not only Toast.show().
    Handler(Looper.getMainLooper()).post {
        Toast.makeText(context.applicationContext, message, duration).show()
    }
}

@Composable
fun EditorScreen(
    initialDocument: CanvasDocument = CanvasDocument(),
    projectId: String = "default",
    projectName: String = "Mi diseño",
    onBack: (() -> Unit)? = null,
    onSave: ((CanvasDocument) -> Unit)? = null,
    onOpenTouchSettings: ((CanvasDocument) -> Unit)? = null
) {
    val context = LocalContext.current
    val persistence = remember { ProjectPersistence(context) }
    val imageImporter = remember { ImageImporter(context) }
    val touchProfile = remember { TouchCalibrationRepository(context).load() }
    val editor = remember { DrawingEditor(EditorState(document = initialDocument)) }
    val coroutineScope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var canvasFitApplied by remember(projectId) { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var lastSmoothedDocumentPoint by remember { mutableStateOf<Offset?>(null) }
    var showLayersPanel by remember { mutableStateOf(false) }
    fun refresh() { tick++ }
    val saveCurrent: () -> Unit = {
        if (onSave != null) onSave.invoke(editor.state.document)
        else persistence.saveProject(projectId, projectName, editor.state.document)
    }
    val saveAndExit: () -> Unit = {
        coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { saveCurrent() } }
                .onSuccess { onBack?.invoke() }
                .onFailure {
                    showEditorToast(context, it.message ?: "No se pudo guardar el proyecto.", Toast.LENGTH_LONG)
                }
        }
    }
    val openTouchSettings: () -> Unit = {
        val snapshot = editor.state.document
        coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (onSave != null) onSave.invoke(snapshot)
                    else persistence.saveProject(projectId, projectName, snapshot)
                }
            }.onSuccess {
                onOpenTouchSettings?.invoke(snapshot)
            }.onFailure {
                showEditorToast(context, it.message ?: "No se pudo guardar antes de abrir los ajustes táctiles.", Toast.LENGTH_LONG)
            }
        }
    }

    BackHandler(enabled = onBack != null) {
        saveAndExit()
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { imageImporter.importIntoPrivateStorage(uri) }
                }.onSuccess { asset ->
                    editor.addImageLayer(
                        relativePath = asset.relativePath,
                        displayName = asset.displayName,
                        imageWidth = asset.width,
                        imageHeight = asset.height
                    )
                    refresh()
                    showEditorToast(context, "Imagen agregada como capa editable.")
                }.onFailure { error ->
                    showEditorToast(
                        context,
                        error.message ?: "No se pudo importar la imagen.",
                        Toast.LENGTH_LONG
                    )
                }
            }
        }
    }

    val state = editor.state

    LaunchedEffect(state.document, projectId, onSave) {
        if (onSave == null) {
            delay(800)
            runCatching {
                withContext(Dispatchers.IO) {
                    persistence.saveProject(projectId, projectName, state.document)
                }
            }.onFailure { error ->
                showEditorToast(
                    context,
                    error.message ?: "No se pudo autoguardar el proyecto.",
                    Toast.LENGTH_LONG
                )
            }
        }
    }

    val imageAssetPaths = state.document.layers
        .filter { it.visible }
        .mapNotNull { (it.content as? LayerContent.Image)?.uri }
        .distinct()
    var imageBitmaps by remember { mutableStateOf(emptyMap<String, ImageBitmap>()) }
    LaunchedEffect(imageAssetPaths) {
        imageBitmaps = emptyMap()
        imageBitmaps = withContext(Dispatchers.IO) {
            val decoded = linkedMapOf<String, ImageBitmap>()
            var remainingPixels = MAX_VISIBLE_IMAGE_DECODE_PIXELS
            for (path in imageAssetPaths) {
                if (remainingPixels <= 0L) break
                val bitmap = imageImporter.decodeBitmap(path, remainingPixels) ?: continue
                decoded[path] = bitmap.asImageBitmap()
                remainingPixels -= bitmap.width.toLong() * bitmap.height.toLong()
            }
            decoded
        }
    }

    val selectedLayer = state.document.layers.firstOrNull { it.id == state.selectedLayerId }
    val selectionColor = MaterialTheme.colorScheme.primary
    val canvasBackground = MaterialTheme.colorScheme.surfaceVariant

    LaunchedEffect(state.selectedLayerId, selectedLayer?.name) {
        renameText = selectedLayer?.name.orEmpty()
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            // Keep the primary save action visible on narrow phones. Secondary tools
            // live on their own horizontally scrollable row below the project title.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    TextButton(
                        onClick = saveAndExit,
                        modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
                    ) { Text("Volver") }
                }
                Column(Modifier.weight(1f)) {
                    Text("KapiArt Studio", style = MaterialTheme.typography.titleMedium)
                    Text(projectName, style = MaterialTheme.typography.labelSmall)
                }
                TextButton(
                    onClick = {
                        coroutineScope.launch {
                            runCatching { withContext(Dispatchers.IO) { saveCurrent() } }
                                .onSuccess {
                                    showEditorToast(context, "Proyecto guardado en este dispositivo.")
                                }
                                .onFailure {
                                    showEditorToast(context, it.message ?: "No se pudo guardar el proyecto.", Toast.LENGTH_LONG)
                                }
                        }
                    },
                    modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
                ) { Text("Guardar") }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TextButton(
                    onClick = { showLayersPanel = !showLayersPanel },
                    modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
                ) { Text(if (showLayersPanel) "Ocultar capas" else "Capas") }
                if (onOpenTouchSettings != null) {
                    TextButton(
                        onClick = openTouchSettings,
                        modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
                    ) { Text("Tacto") }
                }
                TextButton(
                    onClick = { editor.undo(); refresh() },
                    enabled = editor.canUndo(),
                    modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
                ) { Text("↶") }
                TextButton(
                    onClick = { editor.redo(); refresh() },
                    enabled = editor.canRedo(),
                    modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
                ) { Text("↷") }
            }
        }
        if (showLayersPanel) LayerPanel(
            state = state,
            renameText = renameText,
            onRenameText = { renameText = it },
            onCreate = { editor.createLayer("Layer"); refresh() },
            onSelect = { editor.selectLayer(it); refresh() },
            onVisibility = { id, value ->
                editor.selectLayer(id); editor.setLayerVisibility(value); refresh()
            },
            onLock = { id, value ->
                editor.selectLayer(id); editor.setLayerLocked(value); refresh()
            },
            onRename = { editor.renameLayer(renameText); refresh() },
            onDuplicate = { editor.duplicateSelectedLayer(); refresh() },
            onDelete = { editor.deleteSelectedLayer(); refresh() },
            onUp = { editor.moveSelectedLayerUp(); refresh() },
            onDown = { editor.moveSelectedLayerDown(); refresh() },
            onOpacity = { editor.setLayerOpacity(it); refresh() },
            touchTargetScale = touchProfile.touchTargetScale
        )

        Canvas(
            Modifier.fillMaxWidth().weight(1f)
                .onSizeChanged { measured ->
                    if (!canvasFitApplied && measured.width > 0 && measured.height > 0) {
                        val fitScale = (
                            min(
                                measured.width / state.document.width.toFloat(),
                                measured.height / state.document.height.toFloat()
                            ) * 0.92f
                        ).coerceIn(0.05f, 8f)
                        editor.setViewport(editor.state.viewport.copy(scale = fitScale))
                        canvasFitApplied = true
                        refresh()
                    }
                }
                .then(
                    if (state.activeTool == EditorTool.ERASE) {
                        Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    } else {
                        Modifier
                    }
                )
                .pointerInput(state.activeTool, state.selectedLayerId, state.viewport, state.document.width, state.document.height, touchProfile) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var navigation = false
                        var transforming = false
                        if (state.activeTool == EditorTool.DRAW || state.activeTool == EditorTool.ERASE) {
                            val startPoint = ViewportTransform.screenToDocument(
                                down.position,
                                editor.state.viewport,
                                Offset(size.width / 2f, size.height / 2f),
                                state.document.width,
                                state.document.height
                            )
                            editor.beginStroke(startPoint, down.pressure)
                            lastSmoothedDocumentPoint = startPoint
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                val released = event.changes.firstOrNull { it.previousPressed && !it.pressed }
                                if (released != null && !navigation && !transforming && editor.activeStroke() != null) {
                                    val finalPoint = ViewportTransform.screenToDocument(
                                        released.position,
                                        editor.state.viewport,
                                        Offset(size.width / 2f, size.height / 2f),
                                        state.document.width,
                                        state.document.height
                                    )
                                    editor.appendStrokePoint(finalPoint, released.pressure)
                                }
                                when {
                                    transforming -> editor.commitLayerTransformGesture()
                                    !navigation -> editor.commitStroke()
                                }
                                lastSmoothedDocumentPoint = null
                                refresh()
                                break
                            }

                            if (state.activeTool == EditorTool.SELECT) {
                                if (!transforming) {
                                    editor.beginLayerTransformGesture()
                                    transforming = true
                                }
                                val rawZoom = if (pressed.size >= 2) event.calculateZoom() else 1f
                                val zoom = 1f + (rawZoom - 1f) * touchProfile.zoomSensitivity
                                val rotation = if (pressed.size >= 2) event.calculateRotation() else 0f
                                val pan = event.calculatePan() / editor.state.viewport.scale.coerceAtLeast(0.0001f)
                                editor.updateLayerTransformGesture(pan, zoom, rotation)
                                pressed.forEach { it.consume() }
                                refresh()
                                continue
                            }

                            if (pressed.size >= 2) {
                                if (!navigation) { editor.cancelStroke(); navigation = true }
                                lastSmoothedDocumentPoint = null
                                val rawZoom = event.calculateZoom()
                                val zoom = 1f + (rawZoom - 1f) * touchProfile.zoomSensitivity
                                val pan = event.calculatePan()
                                val center = event.calculateCentroid(useCurrent = false)
                                val old = editor.state.viewport
                                val newScale = (old.scale * zoom).coerceIn(0.05f, 8f)
                                val factor = newScale / max(old.scale, 0.0001f)
                                val newTranslation = Offset(
                                    old.translationX + pan.x - (center.x - size.width / 2f) * (factor - 1f),
                                    old.translationY + pan.y - (center.y - size.height / 2f) * (factor - 1f)
                                )
                                editor.setViewport(old.copy(
                                    scale = newScale,
                                    translationX = newTranslation.x,
                                    translationY = newTranslation.y
                                ))
                                pressed.forEach { it.consume() }
                                refresh()
                                continue
                            }

                            val change = pressed.first()
                            val center = Offset(size.width / 2f, size.height / 2f)
                            if (navigation || editor.state.activeTool == EditorTool.PAN) {
                                val delta = change.position - change.previousPosition
                                val old = editor.state.viewport
                                editor.setViewport(old.copy(
                                    translationX = old.translationX + delta.x,
                                    translationY = old.translationY + delta.y
                                ))
                            } else {
                                val documentPoint = ViewportTransform.screenToDocument(
                                    change.position,
                                    editor.state.viewport,
                                    center,
                                    state.document.width,
                                    state.document.height
                                )
                                if (editor.activeStroke() == null) {
                                    editor.beginStroke(documentPoint, change.pressure)
                                    lastSmoothedDocumentPoint = documentPoint
                                } else {
                                    val previousPoint = lastSmoothedDocumentPoint ?: documentPoint
                                    val response = (1f - touchProfile.strokeStabilization).coerceIn(0.15f, 1f)
                                    val filteredPoint = previousPoint + (documentPoint - previousPoint) * response
                                    editor.appendStrokePoint(filteredPoint, change.pressure)
                                    lastSmoothedDocumentPoint = filteredPoint
                                }
                            }
                            change.consume()
                            refresh()
                        }
                    }
                }
        ) {
            drawRect(canvasBackground)
            val viewport = state.viewport
            val center = Offset(size.width / 2f, size.height / 2f)
            val documentTopLeft = Offset(
                center.x - state.document.width / 2f,
                center.y - state.document.height / 2f
            )
            withTransform({
                translate(viewport.translationX, viewport.translationY)
                scale(viewport.scale, viewport.scale, pivot = center)
            }) {
                drawRect(
                    Color.White,
                    topLeft = documentTopLeft,
                    size = Size(state.document.width.toFloat(), state.document.height.toFloat())
                )
                withTransform({
                    translate(documentTopLeft.x, documentTopLeft.y)
                }) {
                    state.document.layers.filter { it.visible }.forEach { layer ->
                    when (val content = layer.content) {
                        is LayerContent.Drawing -> {
                            val pivot = LayerTransformMath.contentPivot(content)
                            withTransform({
                                translate(layer.transform.translationX, layer.transform.translationY)
                                rotate(layer.transform.rotation, pivot = pivot)
                                scale(layer.transform.scale, layer.transform.scale, pivot = pivot)
                            }) {
                                content.strokes.forEach { stroke -> drawStroke(stroke, layer.opacity) }
                                if (layer.id == state.selectedLayerId && state.activeTool == EditorTool.SELECT) {
                                    drawSelectionOverlay(content, selectionColor)
                                }
                            }
                        }
                        is LayerContent.Image -> {
                            val image = imageBitmaps[content.uri] ?: return@forEach
                            val imageWidth = content.width.takeIf { it > 0 } ?: image.width
                            val imageHeight = content.height.takeIf { it > 0 } ?: image.height
                            val pivot = Offset(imageWidth / 2f, imageHeight / 2f)
                            withTransform({
                                translate(layer.transform.translationX, layer.transform.translationY)
                                rotate(layer.transform.rotation, pivot = pivot)
                                scale(layer.transform.scale, layer.transform.scale, pivot = pivot)
                            }) {
                                drawImage(
                                    image = image,
                                    dstOffset = IntOffset.Zero,
                                    dstSize = IntSize(imageWidth, imageHeight),
                                    alpha = layer.opacity
                                )
                                if (layer.id == state.selectedLayerId && state.activeTool == EditorTool.SELECT) {
                                    drawRect(
                                        color = selectionColor,
                                        topLeft = Offset.Zero,
                                        size = Size(imageWidth.toFloat(), imageHeight.toFloat()),
                                        style = DrawStroke(width = 2f)
                                    )
                                }
                            }
                        }
                        else -> Unit
                    }
                }
                editor.activeStroke()?.let { active ->
                        val layer = state.document.layers.firstOrNull { it.id == state.selectedLayerId }
                        if (layer != null) {
                            val pivot = LayerTransformMath.contentPivot(layer.content)
                            withTransform({
                                translate(layer.transform.translationX, layer.transform.translationY)
                                rotate(layer.transform.rotation, pivot = pivot)
                                scale(layer.transform.scale, layer.transform.scale, pivot = pivot)
                            }) {
                                drawStroke(active, 1f)
                            }
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0xFF241A19L, 0xFF4C352FL, 0xFFF2A2A0L, 0xFFE6817BL, 0xFFFFF4EBL).forEach { color ->
                Button(
                    onClick = { editor.setColor(color); refresh() },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size((48f * touchProfile.touchTargetScale).dp)
                ) { Text("●", color = Color(color.toInt())) }
            }
            Column(Modifier.weight(1f)) {
                Text("Pincel " + state.brushSize.toInt())
                Slider(value = state.brushSize, onValueChange = { editor.setBrushSize(it); refresh() }, valueRange = 1f..80f)
            }
            Column(Modifier.weight(1f)) {
                Text("Opacidad pincel " + (state.brushOpacity * 100).toInt() + "%")
                Slider(value = state.brushOpacity, onValueChange = { editor.setBrushOpacity(it); refresh() }, valueRange = 0.05f..1f)
            }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = state.activeTool == EditorTool.DRAW,
                onClick = { editor.setTool(EditorTool.DRAW); refresh() },
                label = { Text("Pincel") },
                modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
            )
            FilterChip(
                selected = state.activeTool == EditorTool.ERASE,
                onClick = { editor.setTool(EditorTool.ERASE); refresh() },
                label = { Text("Borrador") },
                modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
            )
            FilterChip(
                selected = state.activeTool == EditorTool.PAN,
                onClick = { editor.setTool(EditorTool.PAN); refresh() },
                label = { Text("Pan") },
                modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
            )
            FilterChip(
                selected = state.activeTool == EditorTool.SELECT,
                onClick = { editor.setTool(EditorTool.SELECT); refresh() },
                label = { Text("Transformar") },
                modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
            )
            FilterChip(
                selected = false,
                onClick = { imagePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp")) },
                label = { Text("＋ Imagen") },
                modifier = Modifier.heightIn(min = (48f * touchProfile.touchTargetScale).dp)
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Text("Zoom " + (state.viewport.scale * 100).toInt() + "%")
            Text("Capa: " + (selectedLayer?.name ?: "—"))
            Text(if (state.activeTool == EditorTool.SELECT) "1 dedo = mover · 2 dedos = mover/escala/rotación" else "2 dedos = zoom/pan")
        }
    }
    @Suppress("UNUSED_VARIABLE") val forceRecompose = tick
}

@Composable
private fun LayerPanel(
    state: EditorState,
    renameText: String,
    onRenameText: (String) -> Unit,
    onCreate: () -> Unit,
    onSelect: (String) -> Unit,
    onVisibility: (String, Boolean) -> Unit,
    onLock: (String, Boolean) -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onOpacity: (Float) -> Unit,
    touchTargetScale: Float
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(
                onClick = onCreate,
                modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)
            ) { Text("+ Capa") }
            OutlinedTextField(
                value = renameText,
                onValueChange = onRenameText,
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Nombre") }
            )
            TextButton(
                onClick = onRename,
                modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)
            ) { Text("Renombrar") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onDuplicate, enabled = state.selectedLayerId != null, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) { Text("Duplicar") }
            TextButton(onClick = onDelete, enabled = state.document.layers.size > 1, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) { Text("Eliminar") }
            TextButton(onClick = onUp, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) { Text("↑") }
            TextButton(onClick = onDown, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) { Text("↓") }
        }
        LazyColumn(Modifier.heightIn(max = 150.dp)) {
            items(state.document.layers.asReversed(), key = { it.id }) { layer ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = (48f * touchTargetScale).dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = { onVisibility(layer.id, !layer.visible) }, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) {
                        Text(if (layer.visible) "👁" else "·")
                    }
                    TextButton(onClick = { onLock(layer.id, !layer.locked) }, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) {
                        Text(if (layer.locked) "🔒" else "🔓")
                    }
                    Text(
                        layer.name,
                        modifier = Modifier.weight(1f),
                        style = if (layer.id == state.selectedLayerId) MaterialTheme.typography.labelLarge
                        else MaterialTheme.typography.bodyMedium
                    )
                    TextButton(onClick = { onSelect(layer.id) }, modifier = Modifier.heightIn(min = (48f * touchTargetScale).dp)) {
                        Text(if (layer.id == state.selectedLayerId) "●" else "○")
                    }
                }
            }
        }
        Text("Opacidad de capa " + ((state.document.layers.firstOrNull { it.id == state.selectedLayerId }?.opacity ?: 1f) * 100).toInt() + "%")
        Slider(
            value = state.document.layers.firstOrNull { it.id == state.selectedLayerId }?.opacity ?: 1f,
            onValueChange = onOpacity,
            valueRange = 0f..1f
        )
    }
}

private const val MAX_VISIBLE_IMAGE_DECODE_PIXELS = 24_000_000L

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStroke(stroke: Stroke, layerOpacity: Float) {
    val points = stroke.points
    if (points.isEmpty()) return
    val erasing = stroke.tool == StrokeTool.ERASER
    val color = if (erasing) Color.Transparent
    else Color(stroke.colorArgb.toInt()).copy(alpha = stroke.opacity * layerOpacity)
    val blendMode = if (erasing) BlendMode.Clear else BlendMode.SrcOver

    if (points.size == 1) {
        drawCircle(
            color = color,
            radius = (stroke.size * points.first().pressure.coerceIn(0.05f, 1.5f)) / 2f,
            center = Offset(points.first().x, points.first().y),
            blendMode = blendMode
        )
        return
    }

    points.zipWithNext().forEach { (start, end) ->
        val pressure = ((start.pressure + end.pressure) / 2f).coerceIn(0.05f, 1.5f)
        drawLine(
            color = color,
            start = Offset(start.x, start.y),
            end = Offset(end.x, end.y),
            strokeWidth = (stroke.size * pressure).coerceAtLeast(1f),
            cap = StrokeCap.Round,
            blendMode = blendMode
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSelectionOverlay(drawing: LayerContent.Drawing, selectionColor: Color) {
    val points = drawing.strokes.flatMap { it.points }
    if (points.isEmpty()) return
    val minX = points.minOf { it.x }
    val minY = points.minOf { it.y }
    val maxX = points.maxOf { it.x }
    val maxY = points.maxOf { it.y }
    drawRect(
        color = selectionColor,
        topLeft = Offset(minX, minY),
        size = Size((maxX - minX).coerceAtLeast(1f), (maxY - minY).coerceAtLeast(1f)),
        style = DrawStroke(width = 2f)
    )
}
