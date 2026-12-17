package com.jonhararagi.animeart.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.jonhararagi.animeart.document.CanvasDocument
import com.jonhararagi.animeart.persistence.LocalProjectSummary
import com.jonhararagi.animeart.persistence.ProjectPersistence
import com.jonhararagi.animeart.persistence.RecoveryResult
import java.text.DateFormat
import java.util.Date

@Composable
fun KapiArtHomeScreen(
    onOpenEditor: (LocalProjectSummary, CanvasDocument) -> Unit,
    onOpenFullEditor: () -> Unit,
    onOpenTouchSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { ProjectPersistence(context) }
    var projects by remember { mutableStateOf(repository.listProjects()) }
    var projectName by remember { mutableStateOf("Mi primer diseño") }
    var widthText by remember { mutableStateOf("1080") }
    var heightText by remember { mutableStateOf("1080") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<LocalProjectSummary?>(null) }
    val scrollState = rememberScrollState()

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("KapiArt Studio", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Tu espacio creativo. Tus proyectos se guardan en este dispositivo.",
                style = MaterialTheme.typography.bodyMedium
            )

            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Crear un diseño", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it.take(80) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Nombre del proyecto") }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = widthText,
                            onValueChange = { widthText = it.filter(Char::isDigit).take(5) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Ancho px") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it.filter(Char::isDigit).take(5) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Alto px") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                    if (errorMessage != null) {
                        Text(errorMessage!!, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        enabled = projects.size < 40,
                        onClick = {
                            val width = widthText.toIntOrNull()
                            val height = heightText.toIntOrNull()
                            val validDimensions = width != null && height != null &&
                                width in 1..8192 && height in 1..8192 &&
                                width.toLong() * height.toLong() <= 40_000_000L
                            if (!validDimensions) {
                                errorMessage = "Usá medidas entre 1 y 8192 px, con un máximo de 40 megapíxeles."
                            } else {
                                runCatching {
                                    repository.createProject(
                                        projectName,
                                        CanvasDocument(width = width!!, height = height!!)
                                    )
                                }.onSuccess { summary ->
                                    projects = repository.listProjects()
                                    errorMessage = null
                                    val loaded = repository.loadProject(summary.id)
                                    if (loaded is RecoveryResult.Loaded) onOpenEditor(summary, loaded.document)
                                    else errorMessage = "El proyecto se creó, pero no se pudo volver a abrir."
                                }.onFailure {
                                    errorMessage = it.message ?: "No se pudo crear el proyecto."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
                    ) {
                        Text(if (projects.size < 40) "Crear y empezar a editar" else "Biblioteca completa")
                    }
                    if (projects.size >= 40) {
                        Text("La biblioteca llegó a 40 proyectos. Borrá uno para crear otro.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mis diseños", style = MaterialTheme.typography.titleLarge)
                Text("${projects.size}/40", style = MaterialTheme.typography.labelMedium)
            }

            if (projects.isEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "Todavía no hay proyectos guardados. Creá tu primer lienzo para empezar.",
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                projects.take(40).forEach { project ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(project.name, style = MaterialTheme.typography.titleMedium)
                            val dimensions = if (project.width > 0 && project.height > 0) {
                                "${project.width} × ${project.height} px"
                            } else {
                                "Datos del proyecto no disponibles"
                            }
                            Text(
                                "$dimensions · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(project.updatedAt))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (!project.isReadable) {
                                Text(
                                    "No se puede interpretar este archivo. Se conserva sin modificar.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        when (val loaded = repository.loadProject(project.id)) {
                                            is RecoveryResult.Loaded -> onOpenEditor(project, loaded.document)
                                            else -> errorMessage = "No se pudo abrir el proyecto. El archivo original se conservó."
                                        }
                                    },
                                    enabled = project.isReadable,
                                    modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                                ) { Text("Abrir") }
                                OutlinedButton(
                                    onClick = {
                                        runCatching { repository.duplicateProject(project.id) }
                                            .onSuccess { projects = repository.listProjects() }
                                            .onFailure { errorMessage = it.message ?: "No se pudo duplicar." }
                                    },
                                    enabled = project.isReadable && projects.size < 40,
                                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                                ) { Text("Copiar") }
                                OutlinedButton(
                                    onClick = { pendingDelete = project },
                                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                                ) { Text("Borrar") }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = onOpenTouchSettings,
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 52.dp)
            ) {
                Text("Pantalla y tacto inteligente")
            }
            Text(
                "Probá la precisión de la pantalla y ajustá la respuesta del pincel, el zoom y los controles.",
                style = MaterialTheme.typography.bodySmall
            )

            OutlinedButton(
                onClick = onOpenFullEditor,
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
            ) {
                Text("Abrir editor completo actual")
            }
            Text(
                "El editor completo sigue disponible mientras migramos sus herramientas al nuevo editor Android.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(12.dp))
        }
    }

    pendingDelete?.let { project ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Borrar proyecto") },
            text = { Text("Se eliminará \"${project.name}\" de este dispositivo. Esta acción no se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    repository.deleteProject(project.id)
                    projects = repository.listProjects()
                    pendingDelete = null
                }) { Text("Borrar") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancelar") }
            }
        )
    }
}
