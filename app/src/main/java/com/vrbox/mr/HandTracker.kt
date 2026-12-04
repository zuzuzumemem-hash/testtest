package com.vrbox.mr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlin.math.hypot

data class HandState(
    val detected: Boolean = false,
    val landmarks: List<PointF> = emptyList(),
    val cursorX: Float = 0.5f,   // Normalized [0..1]
    val cursorY: Float = 0.5f,   // Normalized [0..1]
    val isPinching: Boolean = false
)

class HandTracker(
    context: Context,
    private val onHandUpdate: (HandState) -> Unit
) {
    private var handLandmarker: HandLandmarker? = null

    // Hysteresis thresholds to avoid pinch flicker
    private val pinchStartThreshold = 0.055f
    private val pinchReleaseThreshold = 0.080f
    private var currentPinchState = false

    // EMA smoothing for jitter-free cursor
    private var smoothX = 0.5f
    private var smoothY = 0.5f
    private val smoothAlpha = 0.35f

    // Throttle AI inference to ~20 FPS to prevent phone overheating inside VR Box
    private var lastInferenceMs = 0L
    private val minInferenceIntervalMs = 50L

    init {
        setupLandmarker(context)
    }

    private fun setupLandmarker(context: Context) {
        try {
            val baseOptions = BaseOptions.builder()
                .setDelegate(Delegate.GPU)
                .setModelAssetPath("hand_landmarker.task")
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.55f)
                .setMinTrackingConfidence(0.55f)
                .setResultListener { result, _ -> handleResult(result) }
                .setErrorListener { /* Ignore transient frame errors */ }
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            // Fallback to CPU delegate if GPU delegate is not supported on this device
            val cpuOptions = BaseOptions.builder()
                .setDelegate(Delegate.CPU)
                .setModelAssetPath("hand_landmarker.task")
                .build()
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(cpuOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setResultListener { result, _ -> handleResult(result) }
                .build()
            handLandmarker = HandLandmarker.createFromOptions(context, options)
        }
    }

    fun processFrame(bitmap: Bitmap) {
        val now = SystemClock.uptimeMillis()
        if (now - lastInferenceMs < minInferenceIntervalMs) return
        lastInferenceMs = now

        val mpImage = BitmapImageBuilder(bitmap).build()
        handLandmarker?.detectAsync(mpImage, now)
    }

    private fun handleResult(result: HandLandmarkerResult) {
        val firstHand = result.landmarks().firstOrNull()
        if (firstHand == null || firstHand.size < 21) {
            currentPinchState = false
            onHandUpdate(HandState(detected = false))
            return
        }

        val points = firstHand.map { PointF(it.x(), it.y()) }
        val thumbTip = points[4]
        val indexTip = points[8]

        // Midpoint between thumb & index feels most natural for pinch-to-click
        val rawX = (thumbTip.x + indexTip.x) * 0.5f
        val rawY = (thumbTip.y + indexTip.y) * 0.5f

        smoothX += (rawX - smoothX) * smoothAlpha
        smoothY += (rawY - smoothY) * smoothAlpha

        val pinchDist = hypot(thumbTip.x - indexTip.x, thumbTip.y - indexTip.y)
        currentPinchState = if (currentPinchState) {
            pinchDist < pinchReleaseThreshold
        } else {
            pinchDist < pinchStartThreshold
        }

        onHandUpdate(
            HandState(
                detected = true,
                landmarks = points,
                cursorX = smoothX.coerceIn(0f, 1f),
                cursorY = smoothY.coerceIn(0f, 1f),
                isPinching = currentPinchState
            )
        )
    }

    fun close() {
        handLandmarker?.close()
        handLandmarker = null
    }
}
