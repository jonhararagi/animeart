package com.jonhararagi.animeart.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import android.os.Build
import com.jonhararagi.animeart.touch.TouchCalibrationProfile
import com.jonhararagi.animeart.touch.TouchCalibrationRepository
import com.jonhararagi.animeart.touch.TouchDisplayDiagnostics
import com.jonhararagi.animeart.touch.TouchProfileAdvisor
import com.jonhararagi.animeart.touch.TouchProfileMode
import com.jonhararagi.animeart.touch.TouchTraceAnalyzer
import com.jonhararagi.animeart.touch.TouchTraceMetrics
import com.jonhararagi.animeart.touch.TouchTraceSample
import kotlin.math.min
import kotlin.math.sqrt

@Composable
fun TouchCalibrationScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val repository = remember { TouchCalibrationRepository(context) }
    val diagnostics = remember { TouchDisplayDiagnostics.read(context) }
    var profile by remember { mutableStateOf(repository.load()) }
    val tapErrorsDp = remember { mutableStateMapOf<Int, Float>() }
    var missedTaps by remember { mutableIntStateOf(0) }
    var multiTouchObserved by remember { mutableStateOf(false) }
    var maximumPointers by remember { mutableIntStateOf(1) }
    val traceSamples = remember { mutableStateListOf<TouchTraceSample>() }
    var traceMetrics by remember { mutableStateOf<TouchTraceMetrics?>(null) }

    val averageErrorDp = tapErrorsDp.values
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.toFloat()
    val recommendedMode = TouchProfileAdvisor.recommendFromTrace(traceMetrics)
    val recommendedProfile = recommendedMode?.let(TouchCalibrationProfile::preset)
    val boardBackground = MaterialTheme.colorScheme.surfaceVariant
    val targetColor = MaterialTheme.colorScheme.primary
    val completedTargetColor = MaterialTheme.colorScheme.tertiary

    val onMeasuredTap: (Offset, IntSize) -> Unit = { position, boardSize ->
        val fractions = listOf(0.18f, 0.5f, 0.82f)
        val targets = buildList {
            for (row in 0..2) {
                for (column in 0..2) {
                    add(
                        Triple(
                            row * 3 + column,
                            Offset(
                                boardSize.width * fractions[column],
                                boardSize.height * fractions[row]
                            ),
                            row to column
                        )
                    )
                }
            }
        }
        val nearest = targets.minByOrNull { (_, target, _) ->
            val dx = target.x - position.x
            val dy = target.y - position.y
            dx * dx + dy * dy
        }
        if (nearest != null && nearest.first !in tapErrorsDp) {
            val dx = nearest.second.x - position.x
            val dy = nearest.second.y - position.y
            val distancePx = sqrt(dx * dx + dy * dy)
            val acceptanceRadiusPx = min(boardSize.width, boardSize.height) * 0.17f
            if (distancePx <= acceptanceRadiusPx) {
                tapErrorsDp[nearest.first] = distancePx / density
            } else {
                missedTaps++
            }
        }
    }
    val currentOnMeasuredTap by rememberUpdatedState(onMeasuredTap)
    val onPointerCount: (Int) -> Unit = { active ->
        if (active >= 2) {
            multiTouchObserved = true
            maximumPointers = maxOf(maximumPointers, active)
        }
    }
    val currentOnPointerCount by rememberUpdatedState(onPointerCount)
    val onTraceStart: () -> Unit = {
        traceSamples.clear()
        traceMetrics = null
    }
    val currentOnTraceStart by rememberUpdatedState(onTraceStart)
    val onTraceSample: (TouchTraceSample) -> Unit = { sample ->
        traceSamples.add(sample)
    }
    val currentOnTraceSample by rememberUpdatedState(onTraceSample)
    val onTraceFinished: () -> Unit = {
        traceMetrics = TouchTraceAnalyzer.analyze(traceSamples.toList(), density)
    }
    val currentOnTraceFinished by rememberUpdatedState(onTraceFinished)

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                KapiArtMascot(Modifier.size(68.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pantalla y tacto inteligente", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Diagnóstico local y ajuste del comportamiento táctil de KapiArt.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.heightIn(min = (48f * profile.touchTargetScale).dp)
                ) { Text("Volver") }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Pantalla detectada", style = MaterialTheme.typography.titleMedium)
                    Text("Resolución: ${diagnostics.widthPixels} × ${diagnostics.heightPixels} px")
                    Text("Densidad Android: ${diagnostics.densityDpi} dpi")
                    Text(
                        if (diagnostics.refreshRateHz > 0f) {
                            "Frecuencia informada: ${(diagnostics.refreshRateHz * 10f).toInt() / 10f} Hz"
                        } else {
                            "Frecuencia informada: no disponible"
                        }
                    )
                    Text("Umbral de movimiento del sistema: ${diagnostics.touchSlopPixels} px")
                    Text(
                        "Velocidad mínima de gesto: ${diagnostics.minimumFlingVelocityPixels} px/s",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Son métricas que Android expone a la app. No revelan ni modifican la sensibilidad eléctrica del digitalizador.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Prueba de precisión", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tocá una vez cada uno de los nueve puntos. Esta prueba mide tu colocación respecto del centro, no la precisión física del digitalizador.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Canvas(
                        modifier = Modifier.fillMaxWidth().height(224.dp)
                            .background(boardBackground, RoundedCornerShape(16.dp))
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    currentOnMeasuredTap(down.position, IntSize(size.width, size.height))
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val activePointers = event.changes.count { it.pressed }
                                        currentOnPointerCount(activePointers)
                                        if (activePointers == 0) break
                                    }
                                }
                            }
                    ) {
                        val fractions = listOf(0.18f, 0.5f, 0.82f)
                        for (row in 0..2) {
                            for (column in 0..2) {
                                val index = row * 3 + column
                                val center = Offset(
                                    size.width * fractions[column],
                                    size.height * fractions[row]
                                )
                                val completed = tapErrorsDp.containsKey(index)
                                drawCircle(
                                    color = if (completed) completedTargetColor else targetColor,
                                    radius = if (completed) 19.dp.toPx() else 16.dp.toPx(),
                                    center = center
                                )
                                drawCircle(color = Color.White, radius = 5.dp.toPx(), center = center)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Objetivos: ${tapErrorsDp.size}/9")
                        Text("Fuera de zona: $missedTaps")
                    }
                    Text(
                        averageErrorDp?.let { "Distancia a los centros: ${(it * 10f).toInt() / 10f} dp" }
                            ?: "Todavía no hay mediciones suficientes.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (multiTouchObserved) {
                        Text("Multitáctil detectado: hasta $maximumPointers puntos simultáneos.")
                    } else {
                        Text("Multitáctil: todavía no se detectó. Probá apoyando dos dedos a la vez.")
                    }
                    OutlinedButton(
                        onClick = {
                            tapErrorsDp.clear()
                            missedTaps = 0
                            multiTouchObserved = false
                            maximumPointers = 1
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = (48f * profile.touchTargetScale).dp)
                    ) { Text("Repetir prueba") }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Prueba de trazo continuo", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Dibujá una línea horizontal de izquierda a derecha siguiendo la guía. KapiArt registra continuidad, variación respecto de la línea, intervalos entre eventos, presión disponible y tipo de puntero.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Canvas(
                        modifier = Modifier.fillMaxWidth().height(164.dp)
                            .background(boardBackground, RoundedCornerShape(16.dp))
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    currentOnTraceStart()
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        event.changes.filter { it.pressed || it.previousPressed }.forEach { change ->
                                            currentOnTraceSample(
                                                TouchTraceSample(
                                                    xPixels = change.position.x,
                                                    yPixels = change.position.y,
                                                    uptimeMillis = change.uptimeMillis,
                                                    pressure = change.pressure,
                                                    pointerType = change.type.toString()
                                                )
                                            )
                                            change.consume()
                                        }
                                        if (event.changes.none { it.pressed }) break
                                    }
                                    currentOnTraceFinished()
                                }
                            }
                    ) {
                        val guideY = size.height / 2f
                        drawLine(
                            color = targetColor.copy(alpha = 0.65f),
                            start = Offset(size.width * 0.08f, guideY),
                            end = Offset(size.width * 0.92f, guideY),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 7.dp.toPx()))
                        )
                        if (traceSamples.size > 1) {
                            val path = Path().apply {
                                moveTo(traceSamples.first().xPixels, traceSamples.first().yPixels)
                                traceSamples.drop(1).forEach { lineTo(it.xPixels, it.yPixels) }
                            }
                            drawPath(
                                path = path,
                                color = completedTargetColor,
                                style = DrawStroke(width = 3.dp.toPx())
                            )
                        }
                    }
                    Text("Eventos registrados: ${traceSamples.size}")
                    if (traceMetrics != null) {
                        val metrics = traceMetrics!!
                        Text(
                            "Desviación media del recorrido: ${(metrics.meanDeviationDp * 10f).toInt() / 10f} dp"
                        )
                        Text(
                            "Intervalo medio: ${(metrics.averageEventIntervalMillis * 10f).toInt() / 10f} ms · " +
                                "intervalo máximo: ${metrics.maximumEventIntervalMillis} ms"
                        )
                        Text(
                            "Presión media informada: ${(metrics.averagePressure * 100f).toInt()}% · " +
                                "puntero: ${metrics.pointerTypes.joinToString().ifBlank { "no identificado" }}"
                        )
                    } else {
                        Text(
                            "Todavía no hay una muestra completa. Realizá un trazo continuo para obtener métricas.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        "La desviación incluye tanto el movimiento de tu mano como la respuesta que recibe la app; no es una medición independiente del hardware.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            traceSamples.clear()
                            traceMetrics = null
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = (48f * profile.touchTargetScale).dp)
                    ) { Text("Repetir trazo") }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Perfil táctil de KapiArt", style = MaterialTheme.typography.titleMedium)
                    Text("Los cambios se guardan solo en este dispositivo y se aplican al editor nativo.")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            TouchProfileMode.PRECISION,
                            TouchProfileMode.BALANCED,
                            TouchProfileMode.FAST
                        ).forEach { mode ->
                            FilterChip(
                                selected = profile.mode == mode,
                                onClick = {
                                    profile = TouchCalibrationProfile.preset(mode)
                                    repository.save(profile)
                                },
                                modifier = Modifier.heightIn(min = (48f * profile.touchTargetScale).dp),
                                label = {
                                    Text(
                                        when (mode) {
                                            TouchProfileMode.PRECISION -> "Precisión"
                                            TouchProfileMode.BALANCED -> "Equilibrado"
                                            TouchProfileMode.FAST -> "Rápido"
                                            TouchProfileMode.CUSTOM -> "Personalizado"
                                        }
                                    )
                                }
                            )
                        }
                    }

                    Text("Estabilización del pincel: ${(profile.strokeStabilization * 100).toInt()}%")
                    Slider(
                        value = profile.strokeStabilization,
                        onValueChange = {
                            profile = profile.copy(mode = TouchProfileMode.CUSTOM, strokeStabilization = it)
                            repository.save(profile)
                        },
                        valueRange = 0f..0.8f
                    )

                    Text("Respuesta del zoom: ${(profile.zoomSensitivity * 100).toInt()}%")
                    Slider(
                        value = profile.zoomSensitivity,
                        onValueChange = {
                            profile = profile.copy(mode = TouchProfileMode.CUSTOM, zoomSensitivity = it)
                            repository.save(profile)
                        },
                        valueRange = 0.7f..1.4f
                    )

                    Text("Tamaño de controles: ${(profile.touchTargetScale * 100).toInt()}%")
                    Slider(
                        value = profile.touchTargetScale,
                        onValueChange = {
                            profile = profile.copy(mode = TouchProfileMode.CUSTOM, touchTargetScale = it)
                            repository.save(profile)
                        },
                        valueRange = 1f..1.3f
                    )

                    if (recommendedProfile != null) {
                        Text(
                            "Sugerencia para el trazo observado: ${
                                when (recommendedMode) {
                                    TouchProfileMode.PRECISION -> "Precisión"
                                    TouchProfileMode.FAST -> "Rápido"
                                    else -> "Equilibrado"
                                }
                            }.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(
                            onClick = {
                                profile = recommendedProfile
                                repository.save(profile)
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = (48f * profile.touchTargetScale).dp)
                        ) { Text("Aplicar recomendación") }
                    } else {
                        Text(
                            "Completá la prueba de trazo continuo para obtener una sugerencia de estabilización basada en el recorrido observado.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    OutlinedButton(
                        onClick = { profile = repository.reset() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = (48f * profile.touchTargetScale).dp)
                    ) { Text("Restablecer perfil equilibrado") }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}
