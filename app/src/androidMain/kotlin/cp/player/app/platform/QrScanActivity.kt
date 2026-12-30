package cp.player.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CompletableDeferred
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object QrScanBridge {
    const val MODE_CAMERA = "camera"
    const val MODE_GALLERY = "gallery"

    data class Session(
        val mode: String,
        val deferred: CompletableDeferred<QrScanCaptureResult>,
        @Volatile var activityRef: WeakReference<QrScanActivity>? = null,
    )

    private val sessions = ConcurrentHashMap<String, Session>()

    fun register(mode: String): Pair<String, Session> {
        val token = UUID.randomUUID().toString()
        val session = Session(mode = mode, deferred = CompletableDeferred())
        sessions[token] = session
        return token to session
    }

    fun get(token: String?): Session? = token?.let { sessions[it] }

    fun complete(token: String?, result: QrScanCaptureResult) {
        if (token == null) return
        val session = sessions.remove(token) ?: return
        session.deferred.complete(result)
    }

    fun cancel(token: String?) {
        if (token == null) return
        val session = sessions.remove(token) ?: return
        session.deferred.complete(QrScanCaptureResult.Cancelled)
        val activity = session.activityRef?.get() ?: return
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.finish()
            }
        }
    }
}

/**
 * Android 应用内二维码扫描 Activity（CameraX + ML Kit bundled 离线模型 + 相册识图）。
 *
 * - 不打印扫码原文到日志；
 * - 结果仅通过内存 [QrScanBridge] 回传。
 */
class QrScanActivity : ComponentActivity() {

    private var sessionToken: String? = null
    private var completed = false
    private val handled = AtomicBoolean(false)
    private var previewView: PreviewView? = null
    private var statusView: TextView? = null
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val scanner by lazy {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        BarcodeScanning.getClient(options)
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            statusView?.text = "未授予相机权限，可点下方从相册选择二维码图片"
        }
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) {
            if (intent.getStringExtra(EXTRA_MODE) == QrScanBridge.MODE_GALLERY) {
                completeAndFinish(QrScanCaptureResult.Cancelled)
            }
            return@registerForActivityResult
        }
        decodeFromUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra(EXTRA_SESSION_TOKEN)
        val session = QrScanBridge.get(token)
        if (token == null || session == null) {
            finish()
            return
        }
        sessionToken = token
        session.activityRef = WeakReference(this)

        if (session.mode == QrScanBridge.MODE_GALLERY) {
            buildGalleryPlaceholderUi()
            pickImageLauncher.launch("image/*")
        } else {
            buildCameraUi()
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                startCamera()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    private fun buildGalleryPlaceholderUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#111114"))
        }
        val text = TextView(this).apply {
            text = "正在解析二维码图片…"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }
        statusView = text
        root.addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
    }

    private fun buildCameraUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        val preview = PreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        previewView = preview
        root.addView(preview)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#80000000"))
            val p = dp(12)
            setPadding(p, p + dp(20), p, p)
        }
        val closeBtn = Button(this).apply {
            text = "关闭"
            setOnClickListener { completeAndFinish(QrScanCaptureResult.Cancelled) }
        }
        val title = TextView(this).apply {
            text = "扫描二维码授权"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        }
        topBar.addView(closeBtn)
        topBar.addView(title)
        root.addView(topBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#80000000"))
            val p = dp(16)
            setPadding(p, p, p, p + dp(16))
        }
        val status = TextView(this).apply {
            text = "将二维码放入取景框内"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        statusView = status
        val galleryBtn = Button(this).apply {
            text = "从相册选择图片"
            setOnClickListener { pickImageLauncher.launch("image/*") }
        }
        bottomBar.addView(status)
        bottomBar.addView(galleryBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        root.addView(bottomBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun startCamera() {
        val preview = previewView ?: return
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val cameraProvider = runCatching { providerFuture.get() }.getOrElse { e ->
                completeAndFinish(QrScanCaptureResult.Unavailable(e.message ?: "无法启动相机"))
                return@addListener
            }
            val cameraPreview = Preview.Builder().build().also {
                it.surfaceProvider = preview.surfaceProvider
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { imageAnalysis ->
                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        val mediaImage = imageProxy.image
                        if (mediaImage == null || handled.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                        scanner.process(inputImage)
                            .addOnSuccessListener { barcodes ->
                                val raw = barcodes.firstNotNullOfOrNull { it.rawValue?.takeIf(String::isNotBlank) }
                                if (raw != null && handled.compareAndSet(false, true)) {
                                    runOnUiThread { completeAndFinish(QrScanCaptureResult.Scanned(raw)) }
                                }
                            }
                            .addOnCompleteListener { imageProxy.close() }
                    }
                }
            runCatching {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, cameraPreview, analysis)
            }.onFailure { e ->
                completeAndFinish(QrScanCaptureResult.Unavailable(e.message ?: "相机绑定失败"))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun decodeFromUri(uri: Uri) {
        val inputImage = runCatching { InputImage.fromFilePath(this, uri) }.getOrElse { e ->
            completeAndFinish(QrScanCaptureResult.Unavailable(e.message ?: "无法读取所选图片"))
            return
        }
        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                val raw = barcodes.firstNotNullOfOrNull { it.rawValue?.takeIf(String::isNotBlank) }
                if (raw != null) {
                    completeAndFinish(QrScanCaptureResult.Scanned(raw))
                } else {
                    completeAndFinish(QrScanCaptureResult.Unavailable("未在图片中识别到有效二维码"))
                }
            }
            .addOnFailureListener { e ->
                completeAndFinish(QrScanCaptureResult.Unavailable(e.message ?: "二维码解析失败"))
            }
    }

    private fun completeAndFinish(result: QrScanCaptureResult) {
        if (completed) return
        completed = true
        QrScanBridge.complete(sessionToken, result)
        finish()
    }

    override fun onDestroy() {
        runCatching { scanner.close() }
        analysisExecutor.shutdownNow()
        if (!completed) {
            completed = true
            QrScanBridge.complete(sessionToken, QrScanCaptureResult.Cancelled)
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        private const val EXTRA_SESSION_TOKEN = "qr_scan_session_token"
        private const val EXTRA_MODE = "qr_scan_mode"

        fun start(context: Context, token: String, mode: String) {
            val intent = Intent(context, QrScanActivity::class.java).apply {
                putExtra(EXTRA_SESSION_TOKEN, token)
                putExtra(EXTRA_MODE, mode)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
