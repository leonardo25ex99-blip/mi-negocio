package com.leonardo.minegocio.generador

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var archivoCallback: ValueCallback<Array<Uri>>? = null
    private var fotoUri: Uri? = null

    private val elegirArchivo =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            archivoCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
            archivoCallback = null
        }

    private val tomarFoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            val u = fotoUri
            archivoCallback?.onReceiveValue(if (ok && u != null) arrayOf(u) else null)
            archivoCallback = null
        }

    private val pedirPermiso =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun programarRevision() {
        val req = PeriodicWorkRequestBuilder<RevisarSolicitudes>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork("revisar_solicitudes", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pedirPermiso.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        setContentView(web)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            setSupportMultipleWindows(false)
        }
        web.addJavascriptInterface(Puente(), "Android")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView, request: WebResourceRequest
            ): WebResourceResponse? = loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean {
                val url = request.url
                if (url.host == "appassets.androidplatform.net") return false
                abrirExterno(url)
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                archivoCallback?.onReceiveValue(null)
                archivoCallback = filePathCallback
                val esImagen = fileChooserParams.acceptTypes.any { it.startsWith("image") }
                return try {
                    if (esImagen && fileChooserParams.isCaptureEnabled) {
                        val carpeta = File(cacheDir, "fotos").apply { mkdirs() }
                        val f = File(carpeta, "foto_${System.currentTimeMillis()}.jpg")
                        val u = FileProvider.getUriForFile(
                            this@MainActivity, "$packageName.archivos", f
                        )
                        fotoUri = u
                        tomarFoto.launch(u)
                    } else {
                        elegirArchivo.launch(if (esImagen) "image/*" else "*/*")
                    }
                    true
                } catch (e: Exception) {
                    archivoCallback = null
                    Toast.makeText(this@MainActivity, "No se pudo abrir la cámara", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("window.atras ? window.atras() : false") { r ->
                    if (r != "true") finish()
                }
            }
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    private fun abrirExterno(url: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No hay app para abrir este enlace", Toast.LENGTH_SHORT).show()
        }
    }

    inner class Puente {
        /** Guarda la sesión del administrador para revisar solicitudes en segundo plano. */
        @JavascriptInterface
        fun guardarSesion(refreshToken: String, apiKey: String, projectId: String) {
            val p = getSharedPreferences(RevisarSolicitudes.PREFS, MODE_PRIVATE)
            val e = p.edit()
                .putString("rt", refreshToken)
                .putString("key", apiKey)
                .putString("project", projectId)
            if (p.getLong("ultimo", 0L) == 0L) e.putLong("ultimo", System.currentTimeMillis())
            e.apply()
            runOnUiThread { programarRevision() }
        }

        @JavascriptInterface
        fun borrarSesion() {
            getSharedPreferences(RevisarSolicitudes.PREFS, MODE_PRIVATE).edit().clear().apply()
            WorkManager.getInstance(this@MainActivity).cancelUniqueWork("revisar_solicitudes")
        }

        /** Marca como vistas las solicitudes hasta esa fecha (para no avisar de nuevo). */
        @JavascriptInterface
        fun vistos(hasta: Double) {
            val p = getSharedPreferences(RevisarSolicitudes.PREFS, MODE_PRIVATE)
            val t = hasta.toLong()
            if (t > p.getLong("ultimo", 0L)) p.edit().putLong("ultimo", t).apply()
        }

        @JavascriptInterface
        fun copiar(texto: String) {
            runOnUiThread {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Generador Mi Negocio", texto))
                Toast.makeText(this@MainActivity, "Copiado", Toast.LENGTH_SHORT).show()
            }
        }

        /** Abre el menú de compartir (WhatsApp, correo…) con un texto. */
        @JavascriptInterface
        fun compartirTexto(texto: String) {
            runOnUiThread {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, texto)
                }
                try {
                    startActivity(Intent.createChooser(i, "Compartir"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "No se pudo compartir", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
