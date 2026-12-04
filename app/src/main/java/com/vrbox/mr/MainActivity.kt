package com.vrbox.mr

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var stereoView: StereoMRView
    private lateinit var handTracker: HandTracker
    private lateinit var headTracker: HeadTracker

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var webSurfaceBitmap: Bitmap? = null
    private var webSurfaceCanvas: Canvas? = null

    // Track Pinch gesture transitions -> real WebView touch events
    private var wasPinching = false
    private var pinchDownTime = 0L

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCameraPassthrough()
        } else {
            Toast.makeText(this, "يجب منح إذن الكاميرا لتشغيل الواقع المختلط وتتبع اليد", Toast.LENGTH_LONG).show()
        }
    }

    private val renderLoop = object : Runnable {
        override fun run() {
            captureWebViewFrame()
            stereoView.headYawRad = headTracker.yawOffsetRad
            stereoView.headPitchRad = headTracker.pitchOffsetRad
            stereoView.invalidate()
            mainHandler.postDelayed(this, 33L) // ~30 FPS WebView mirror + smooth VR redraw
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        enableImmersiveFullscreen()

        webView = findViewById(R.id.hiddenWebView)
        stereoView = findViewById(R.id.stereoMrView)

        setupBrowser()
        headTracker = HeadTracker(this)
        handTracker = HandTracker(this) { newHandState ->
            mainHandler.post {
                stereoView.handState = newHandState
                dispatchHandInteraction(newHandState)
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraPassthrough()
        } else {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        headTracker.start()
        mainHandler.post(renderLoop)
    }

    override fun onPause() {
        super.onPause()
        headTracker.stop()
        mainHandler.removeCallbacks(renderLoop)
    }

    override fun onDestroy() {
        super.onDestroy()
        handTracker.close()
        cameraExecutor.shutdown()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupBrowser() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()

        // Start with a clean quick-launch portal (YouTube, Google, Spotify Web, Wikipedia)
        val homeHtml = """
            <!DOCTYPE html>
            <html lang="ar" dir="rtl">
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                body { margin:0; font-family: sans-serif; background:#0f172a; color:#fff; display:flex; flex-direction:column; align-items:center; justify-content:center; height:100vh; }
                h1 { font-size:28px; margin-bottom:24px; color:#c7d2fe; }
                .grid { display:grid; grid-template-columns:repeat(2, 220px); gap:18px; }
                a { display:flex; align-items:center; justify-content:center; height:90px; border-radius:20px; text-decoration:none; color:#fff; font-size:22px; font-weight:bold; background:#1e293b; border:2px solid #4f46e5; }
                a:active { background:#4f46e5; }
              </style>
            </head>
            <body>
              <h1>متصفح الواقع المختلط — اقرص بإصبعك للاختيار</h1>
              <div class="grid">
                <a href="https://m.youtube.com">YouTube</a>
                <a href="https://www.google.com">Google</a>
                <a href="https://open.spotify.com">Spotify Web</a>
                <a href="https://ar.wikipedia.org">Wikipedia</a>
              </div>
            </body>
            </html>
        """.trimIndent()
        webView.loadDataWithBaseURL(null, homeHtml, "text/html", "UTF-8", null)
    }

    private fun startCameraPassthrough() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val cameraProvider = providerFuture.get()
            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                processCameraFrame(imageProxy)
            }

            try {
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    analysis
                )
                // Automatically zoom out to Ultrawide (0.5x) if supported for natural FOV
                camera.cameraInfo.zoomState.observe(this) { zoomState ->
                    if (zoomState != null && zoomState.minZoomRatio < 1.0f) {
                        camera.cameraControl.setZoomRatio(zoomState.minZoomRatio)
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(this, "تعذر تشغيل الكاميرا: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processCameraFrame(imageProxy: ImageProxy) {
        try {
            val bitmap = imageProxy.toBitmap()
            stereoView.cameraBitmap = bitmap
            handTracker.processFrame(bitmap)
        } finally {
            imageProxy.close()
        }
    }

    private fun captureWebViewFrame() {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return

        if (webSurfaceBitmap == null || webSurfaceBitmap?.width != w || webSurfaceBitmap?.height != h) {
            webSurfaceBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            webSurfaceCanvas = Canvas(webSurfaceBitmap!!)
        }
        webSurfaceCanvas?.let { canvas ->
            webView.draw(canvas)
            stereoView.webBitmap = webSurfaceBitmap
        }
    }

    /**
     * Converts 3D hand pinch cursor into real clicks/scrolls on the WebView or Floating Toolbar.
     */
    private fun dispatchHandInteraction(hand: HandState) {
        if (!hand.detected) {
            wasPinching = false
            return
        }

        val eyeW = stereoView.width / 2f
        val eyeH = stereoView.height.toFloat()
        if (eyeW <= 0f || eyeH <= 0f) return

        val eyeX = hand.cursorX * eyeW
        val eyeY = hand.cursorY * eyeH

        // Check Floating Toolbar clicks on Pinch-Down
        if (hand.isPinching && !wasPinching) {
            for (btn in stereoView.toolbarActions) {
                if (btn.rect.contains(eyeX, eyeY)) {
                    when (btn.id) {
                        "back" -> if (webView.canGoBack()) webView.goBack()
                        "youtube" -> webView.loadUrl("https://m.youtube.com")
                        "google" -> webView.loadUrl("https://www.google.com")
                        "recenter" -> headTracker.recenter()
                    }
                    wasPinching = true
                    return
                }
            }
        }

        // Map cursor inside browserRect -> WebView local pixel coordinates
        val bRect = stereoView.lastBrowserRect
        if (bRect.width() > 0f && bRect.height() > 0f && bRect.contains(eyeX, eyeY)) {
            val webX = ((eyeX - bRect.left) / bRect.width()) * webView.width
            val webY = ((eyeY - bRect.top) / bRect.height()) * webView.height
            val now = SystemClock.uptimeMillis()

            when {
                hand.isPinching && !wasPinching -> {
                    pinchDownTime = now
                    val down = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_DOWN, webX, webY, 0)
                    webView.dispatchTouchEvent(down)
                    down.recycle()
                }
                hand.isPinching && wasPinching -> {
                    val move = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_MOVE, webX, webY, 0)
                    webView.dispatchTouchEvent(move)
                    move.recycle()
                }
                !hand.isPinching && wasPinching -> {
                    val up = MotionEvent.obtain(pinchDownTime, now, MotionEvent.ACTION_UP, webX, webY, 0)
                    webView.dispatchTouchEvent(up)
                    up.recycle()
                }
            }
        }
        wasPinching = hand.isPinching
    }
}
