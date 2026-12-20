package com.jonhararagi.animeart

import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import java.io.File
import androidx.core.content.FileProvider
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.widget.Toast
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import com.jonhararagi.animeart.ui.KapiArtTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature
import com.jonhararagi.animeart.document.CanvasDocument
import com.jonhararagi.animeart.persistence.LocalProjectSummary
import com.jonhararagi.animeart.persistence.ProjectPersistence
import com.jonhararagi.animeart.persistence.RecoveryResult
import com.jonhararagi.animeart.ui.EditorScreen
import com.jonhararagi.animeart.ui.KapiArtHomeScreen
import com.jonhararagi.animeart.ui.TouchCalibrationScreen

class MainActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var showingNativeEditor: Boolean = false
    private var nativeTouchBack: (() -> Unit)? = null
    private var pendingFileChooser: ValueCallback<Array<Uri>>? = null
    private var pendingExportBytes: ByteArray? = null
    private var pendingExportName: String = "kapiart.png"

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = pendingFileChooser
            pendingFileChooser = null
            if (callback == null) return@registerForActivityResult

            val selectedUris = if (result.resultCode == RESULT_OK) {
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            } else {
                null
            }
            callback.onReceiveValue(selectedUris)
        }

    private val apkPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val apkUri = if (result.resultCode == RESULT_OK) result.data?.data else null
            if (apkUri == null) {
                Toast.makeText(this, "No se seleccionó ningún APK.", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            try {
                val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    putExtra(Intent.EXTRA_RETURN_RESULT, true)
                }
                startActivity(installIntent)
            } catch (error: Exception) {
                Log.e("AnimeArtApkInstaller", "Could not hand APK to Android Package Installer", error)
                Toast.makeText(
                    this,
                    "Android no pudo abrir el instalador. Abrí el APK desde Archivos y elegí Instalador de paquetes.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    private val exportFileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val bytes = pendingExportBytes
            val name = pendingExportName
            pendingExportBytes = null
            if (result.resultCode != RESULT_OK || result.data?.data == null || bytes == null) {
                Toast.makeText(this, "Export cancelled", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val uri = result.data!!.data!!
            runCatching {
                contentResolver.openOutputStream(uri)?.use { output -> output.write(bytes) }
                    ?: throw IllegalStateException("Could not open the selected destination")
            }.onSuccess {
                Toast.makeText(this, "Saved $name", Toast.LENGTH_LONG).show()
            }.onFailure { error ->
                Toast.makeText(this, error.message ?: "Export failed", Toast.LENGTH_LONG).show()
            }
        }

    private inner class NativeExportBridge {
        @JavascriptInterface
        fun openApkInstaller() {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                    Toast.makeText(
                        this@MainActivity,
                        "Android necesita que autorices la instalación de APK para KapiArt. Activá el permiso y luego tocá Abrir APK otra vez.",
                        Toast.LENGTH_LONG
                    ).show()
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (error: Exception) {
                        Log.w("AnimeArtApkInstaller", "Could not open unknown-apps settings", error)
                    }
                    return@runOnUiThread
                }

                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/vnd.android.package-archive"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try {
                    apkPickerLauncher.launch(picker)
                } catch (error: Exception) {
                    Log.e("AnimeArtApkInstaller", "Could not open APK picker", error)
                    Toast.makeText(this@MainActivity, "No se pudo abrir el selector de APK.", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun saveFile(base64Data: String, mimeType: String, requestedName: String) {
            runOnUiThread {
                try {
                    val safeMime = when (mimeType.substringBefore(';').trim().lowercase()) {
                        "image/png" -> "image/png"
                        "image/jpeg" -> "image/jpeg"
                        "image/webp" -> "image/webp"
                        "application/json" -> "application/json"
                        else -> throw IllegalArgumentException("Unsupported export format")
                    }
                    if (base64Data.length > 70_000_000) throw IllegalArgumentException("Export is too large")
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    if (bytes.isEmpty() || bytes.size > 50 * 1024 * 1024) {
                        throw IllegalArgumentException("Export must be between 1 byte and 50 MB")
                    }
                    val safeName = requestedName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        .take(120).ifBlank { "animeart-export" }
                    pendingExportBytes = bytes
                    pendingExportName = safeName
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = safeMime
                        putExtra(Intent.EXTRA_TITLE, safeName)
                    }
                    exportFileLauncher.launch(intent)
                } catch (error: Exception) {
                    pendingExportBytes = null
                    Toast.makeText(this@MainActivity, error.message ?: "Export failed", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun shareFile(base64Data: String, mimeType: String, requestedName: String) {
            runOnUiThread {
                try {
                    val safeMime = when (mimeType.substringBefore(';').trim().lowercase()) {
                        "image/png" -> "image/png"
                        "image/jpeg" -> "image/jpeg"
                        "image/webp" -> "image/webp"
                        else -> throw IllegalArgumentException("Solo se pueden compartir PNG, JPEG o WebP.")
                    }
                    if (base64Data.length > 70_000_000) throw IllegalArgumentException("La imagen es demasiado grande para compartir.")
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    if (bytes.isEmpty() || bytes.size > 50 * 1024 * 1024) {
                        throw IllegalArgumentException("La imagen debe pesar como máximo 50 MB.")
                    }
                    val safeName = requestedName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        .take(120).ifBlank { "animeart.png" }
                    val shareDir = File(cacheDir, "animeart-share")
                    if (!shareDir.exists() && !shareDir.mkdirs()) {
                        throw IllegalStateException("No se pudo preparar la imagen para compartir.")
                    }
                    shareDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }
                    val sharedFile = File(shareDir, System.currentTimeMillis().toString() + "-" + safeName)
                    sharedFile.writeBytes(bytes)
                    val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", sharedFile)
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = safeMime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newUri(contentResolver, safeName, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Compartir diseño de KapiArt"))
                } catch (error: Exception) {
                    Toast.makeText(this@MainActivity, error.message ?: "No se pudo compartir el diseño.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val currentWebView = webView
                val touchBack = nativeTouchBack
                if (currentWebView == null && touchBack != null) {
                    nativeTouchBack = null
                    touchBack.invoke()
                } else if (currentWebView == null && showingNativeEditor) {
                    showNativeHome()
                } else if (currentWebView == null) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                } else if (currentWebView.canGoBack()) {
                    currentWebView.goBack()
                } else {
                    currentWebView.stopLoading()
                    (currentWebView.parent as? ViewGroup)?.removeView(currentWebView)
                    currentWebView.destroy()
                    webView = null
                    intent.removeExtra(EXTRA_OPEN_FULL_EDITOR)
                    showNativeHome()
                }
            }
        })
        if (intent.getBooleanExtra(EXTRA_OPEN_FULL_EDITOR, false)) {
            showWebEditor(savedInstanceState)
        } else {
            showNativeHome()
        }
    }

    private fun showNativeHome() {
        nativeTouchBack = null
        showingNativeEditor = false
        setContent {
            KapiArtTheme {
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    KapiArtHomeScreen(
                        onOpenEditor = { summary, document -> showNativeEditor(summary, document) },
                        onOpenTouchSettings = { showNativeTouchSettings { showNativeHome() } },
                        onOpenFullEditor = {
                            intent.putExtra(EXTRA_OPEN_FULL_EDITOR, true)
                            showWebEditor(null)
                        }
                    )
                }
            }
        }
    }

    private fun showNativeTouchSettings(onBack: () -> Unit) {
        showingNativeEditor = true
        nativeTouchBack = onBack
        setContent {
            KapiArtTheme {
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    TouchCalibrationScreen(onBack = {
                        nativeTouchBack = null
                        onBack()
                    })
                }
            }
        }
    }

    private fun showNativeEditor(summary: LocalProjectSummary, document: CanvasDocument) {
        nativeTouchBack = null
        showingNativeEditor = true
        setContent {
            KapiArtTheme {
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    EditorScreen(
                        initialDocument = document,
                        projectId = summary.id,
                        projectName = summary.name,
                        onBack = { showNativeHome() },
                        onOpenTouchSettings = { currentDocument ->
                            showNativeTouchSettings { showNativeEditor(summary, currentDocument) }
                        }
                    )
                }
            }
        }
    }

    private fun showWebEditor(savedInstanceState: Bundle?) {
        val offlineValidation = intent.getBooleanExtra("animeart_offline_validation", false)
        Log.i("AnimeArtOffline", "ANIMEART_OFFLINE_INTENT=" + offlineValidation)
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
            val controller = ServiceWorkerControllerCompat.getInstance()
            controller.setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest) =
                    if (offlineValidation) null else loader.shouldInterceptRequest(request.url)
            })
            if (offlineValidation) {
                controller.serviceWorkerWebSettings.setBlockNetworkLoads(true)
                controller.serviceWorkerWebSettings.setCacheMode(android.webkit.WebSettings.LOAD_CACHE_ONLY)
            }
        }

        val view = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            addJavascriptInterface(NativeExportBridge(), "AnimeArtNative")
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            // Android's system picker returns content:// URIs. WebView must be allowed to
            // read those selected items; it still cannot browse arbitrary file:// paths.
            settings.allowContentAccess = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (offlineValidation) {
                settings.blockNetworkLoads = true
                settings.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ONLY
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: WebChromeClient.FileChooserParams
                ): Boolean {
                    pendingFileChooser?.onReceiveValue(null)
                    pendingFileChooser = filePathCallback
                    val acceptTypes = fileChooserParams.acceptTypes
                        .flatMap { it.split(",") }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    val mimeTypes = acceptTypes.filter { it.contains("/") }.distinct()
                    val preferredMime = mimeTypes.firstOrNull() ?: "*/*"
                    val documentPickerIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = preferredMime
                        if (mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
                        putExtra(
                            Intent.EXTRA_ALLOW_MULTIPLE,
                            fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    return try {
                        // ACTION_OPEN_DOCUMENT is more consistent across Android/OEM file providers
                        // than WebView's generic ACTION_GET_CONTENT chooser and grants access only
                        // to the items the user explicitly selects. No broad storage permission needed.
                        fileChooserLauncher.launch(documentPickerIntent)
                        true
                    } catch (documentPickerError: Exception) {
                        Log.w("AnimeArtFilePicker", "Document picker unavailable; trying WebView default picker", documentPickerError)
                        try {
                            fileChooserLauncher.launch(fileChooserParams.createIntent())
                            true
                        } catch (fallbackError: Exception) {
                            pendingFileChooser = null
                            filePathCallback.onReceiveValue(null)
                            Log.e("AnimeArtFilePicker", "Could not open Android image/file picker", fallbackError)
                            Toast.makeText(
                                this@MainActivity,
                                "No se pudo abrir el selector de archivos. Comprueba que haya una app de archivos instalada.",
                                Toast.LENGTH_LONG
                            ).show()
                            false
                        }
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ) = if (offlineValidation) null else loader.shouldInterceptRequest(request.url)

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    handleWebViewLoadError(request.isForMainFrame)
                }
            }
        }

        webView = view
        setContentView(view)

        val restored = savedInstanceState != null && view.restoreState(savedInstanceState) != null
        if (!restored) {
            view.loadUrl(START_URL)
        }

        if (offlineValidation) {
            Log.i("AnimeArtOffline", "ANIMEART_OFFLINE_NETWORK webViewBlockNetworkLoads=" + view.settings.blockNetworkLoads + "; webViewCacheMode=" + view.settings.cacheMode + "; serviceWorkerBlockNetworkLoads=" + if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BLOCK_NETWORK_LOADS)) "true" else "unsupported")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView?.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    /**
     * Deterministic routing seam for WebView load failures. Subresource errors must not
     * tear down the editor or present the recovery UI.
     */
    internal fun handleWebViewLoadError(isMainFrame: Boolean) {
        if (isMainFrame) showLegacyEditor()
    }

    private fun showLegacyEditor() {
        pendingFileChooser?.onReceiveValue(null)
        pendingFileChooser = null
        webView?.apply {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        webView = null

        val recovery = ProjectPersistence(this).loadDocument()

        setContent {
            KapiArtTheme {
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    when (recovery) {
                        is RecoveryResult.Loaded -> EditorScreen(
                            initialDocument = recovery.document,
                            projectId = LEGACY_RECOVERY_PROJECT_ID,
                            projectName = "Recuperación local",
                            onBack = { showNativeHome() },
                            onSave = { document -> ProjectPersistence(this@MainActivity).save(LEGACY_RECOVERY_PROJECT_ID, document) }
                        )
                        RecoveryResult.Missing -> EditorScreen(
                            initialDocument = CanvasDocument(),
                            projectId = LEGACY_RECOVERY_PROJECT_ID,
                            projectName = "Recuperación local",
                            onBack = { showNativeHome() },
                            onSave = { document -> ProjectPersistence(this@MainActivity).save(LEGACY_RECOVERY_PROJECT_ID, document) }
                        )
                        RecoveryResult.Failed -> {
                            var startNewDocument by remember { mutableStateOf(false) }
                            if (startNewDocument) {
                                // Stored recovery remains untouched until an explicit save.
                                EditorScreen(
                                    initialDocument = CanvasDocument(),
                                    projectId = LEGACY_RECOVERY_PROJECT_ID,
                                    projectName = "Recuperación local",
                                    onBack = { showNativeHome() },
                                    onSave = { document -> ProjectPersistence(this@MainActivity).save(LEGACY_RECOVERY_PROJECT_ID, document) }
                                )
                            } else {
                                AlertDialog(
                                    onDismissRequest = {},
                                    title = { Text("No se pudo recuperar el documento") },
                                    text = {
                                        Text(
                                            "Los datos guardados existen, pero no se pueden interpretar. " +
                                                "Se conservarán sin cambios. Puedes cancelar o iniciar un documento nuevo; " +
                                                "solo se reemplazarán si eliges Guardar en el editor."
                                        )
                                    },
                                    confirmButton = {
                                        TextButton(onClick = { startNewDocument = true }) {
                                            Text("Iniciar documento nuevo")
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { finish() }) {
                                            Text("Cancelar")
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        pendingFileChooser?.onReceiveValue(null)
        pendingFileChooser = null
        pendingExportBytes = null
        webView?.apply {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OPEN_FULL_EDITOR = "com.jonhararagi.animeart.OPEN_FULL_EDITOR"
        private const val START_URL = "https://appassets.androidplatform.net/assets/web/index.html"
        private const val LEGACY_RECOVERY_PROJECT_ID = "legacy-recovery"
    }
}
