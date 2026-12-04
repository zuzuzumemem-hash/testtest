package com.vrbox.mr

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

data class ToolbarAction(
    val id: String,
    val label: String,
    val rect: RectF = RectF()
)

/**
 * Renders Side-by-Side Stereoscopic Mixed Reality:
 * 1) Rear Camera Passthrough in both eyes
 * 2) Floating WebView Browser anchored by 3DoF Head Tracking + Stereo Parallax
 * 3) Floating Quick Toolbar (Back, YouTube, Google, Recenter)
 * 4) Real-time MediaPipe Hand Skeleton + Pinch Cursor
 */
class StereoMRView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    @Volatile var cameraBitmap: Bitmap? = null
    @Volatile var webBitmap: Bitmap? = null
    @Volatile var handState: HandState = HandState()
    @Volatile var headYawRad: Float = 0f
    @Volatile var headPitchRad: Float = 0f

    // Browser rect within a single eye viewport (computed each frame for hit-testing)
    val lastBrowserRect = RectF()
    val toolbarActions = listOf(
        ToolbarAction("back", "رجوع"),
        ToolbarAction("youtube", "YouTube"),
        ToolbarAction("google", "Google"),
        ToolbarAction("recenter", "توسيط")
    )

    private val bgPaint = Paint().apply { color = Color.BLACK }
    private val dividerPaint = Paint().apply { color = Color.BLACK; strokeWidth = 6f }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val windowShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 12, 16, 28)
        style = Paint.Style.FILL
    }
    private val windowBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 129, 140, 248)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val toolbarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 24, 30, 48)
        style = Paint.Style.FILL
    }
    private val toolbarHoverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 79, 70, 229)
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val handBonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(165, 255, 255, 255)
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }
    private val handJointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 99, 102, 241)
        style = Paint.Style.FILL
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val lensPath = Path()

    // Standard MediaPipe 21-landmark hand skeleton connections
    private val handConnections = arrayOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        5 to 9, 9 to 10, 10 to 11, 11 to 12,
        9 to 13, 13 to 14, 14 to 15, 15 to 16,
        13 to 17, 17 to 18, 18 to 19, 19 to 20,
        0 to 17
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val eyeW = width / 2f
        val eyeH = height.toFloat()

        // Left Eye (parallax shifted slightly right for 3D depth)
        drawEye(canvas, 0f, 0f, eyeW, eyeH, parallaxPx = +14f, recordHitZones = true)

        // Right Eye (parallax shifted slightly left for 3D depth)
        drawEye(canvas, eyeW, 0f, eyeW, eyeH, parallaxPx = -14f, recordHitZones = false)

        // Center divider line for VR Box lens separator
        canvas.drawLine(eyeW, 0f, eyeW, eyeH, dividerPaint)
    }

    private fun drawEye(
        canvas: Canvas,
        originX: Float,
        originY: Float,
        eyeW: Float,
        eyeH: Float,
        parallaxPx: Float,
        recordHitZones: Boolean
    ) {
        canvas.save()
        canvas.translate(originX, originY)

        // Clip to rounded VR lens window
        lensPath.reset()
        val pad = 12f
        lensPath.addRoundRect(pad, pad, eyeW - pad, eyeH - pad, 56f, 56f, Path.Direction.CW)
        canvas.clipPath(lensPath)

        // 1. Camera Passthrough Background
        cameraBitmap?.let { cam ->
            if (!cam.isRecycled) {
                val dst = RectF(0f, 0f, eyeW, eyeH)
                canvas.drawBitmap(cam, null, dst, bitmapPaint)
            }
        }

        // 2. Compute Floating Browser Window anchored in space via 3DoF Head Tracking
        val winW = eyeW * 0.78f
        val winH = eyeH * 0.62f
        val headShiftX = -headYawRad * eyeW * 0.85f
        val headShiftY = headPitchRad * eyeH * 0.85f

        val left = (eyeW - winW) / 2f + headShiftX + parallaxPx
        val top = (eyeH - winH) / 2f + 22f + headShiftY
        val browserRect = RectF(left, top, left + winW, top + winH)

        if (recordHitZones) {
            lastBrowserRect.set(browserRect)
        }

        // 3. Draw Floating Toolbar above the Browser
        val barH = 48f
        val barGap = 10f
        val btnW = (winW - (toolbarActions.size - 1) * 8f) / toolbarActions.size
        val cursorEyeX = handState.cursorX * eyeW
        val cursorEyeY = handState.cursorY * eyeH

        toolbarActions.forEachIndexed { idx, action ->
            val bx = left + idx * (btnW + 8f)
            val by = top - barH - barGap
            val rect = RectF(bx, by, bx + btnW, by + barH)
            if (recordHitZones) action.rect.set(rect)

            val hovered = handState.detected && rect.contains(cursorEyeX, cursorEyeY)
            canvas.drawRoundRect(rect, 14f, 14f, if (hovered) toolbarHoverPaint else toolbarPaint)
            canvas.drawRoundRect(rect, 14f, 14f, windowBorderPaint)
            canvas.drawText(action.label, rect.centerX(), rect.centerY() + 8f, textPaint)
        }

        // 4. Draw Browser Panel + Live WebView Bitmap
        canvas.drawRoundRect(browserRect, 22f, 22f, windowShadowPaint)
        webBitmap?.let { web ->
            if (!web.isRecycled) {
                canvas.save()
                val clipWin = Path().apply {
                    addRoundRect(browserRect, 20f, 20f, Path.Direction.CW)
                }
                canvas.clipPath(clipWin)
                canvas.drawBitmap(web, null, browserRect, bitmapPaint)
                canvas.restore()
            }
        }
        canvas.drawRoundRect(browserRect, 22f, 22f, windowBorderPaint)

        // 5. Draw Virtual Hand Skeleton & Pinch Cursor
        if (handState.detected && handState.landmarks.size >= 21) {
            val pts = handState.landmarks
            for ((a, b) in handConnections) {
                canvas.drawLine(
                    pts[a].x * eyeW, pts[a].y * eyeH,
                    pts[b].x * eyeW, pts[b].y * eyeH,
                    handBonePaint
                )
            }
            for (pt in pts) {
                canvas.drawCircle(pt.x * eyeW, pt.y * eyeH, 5f, handJointPaint)
            }

            // Pinch / Pointer Cursor
            cursorPaint.color = if (handState.isPinching) {
                Color.argb(240, 16, 185, 129) // Emerald when pinching
            } else {
                Color.argb(220, 255, 255, 255) // White when hovering
            }
            val radius = if (handState.isPinching) 15f else 11f
            canvas.drawCircle(cursorEyeX, cursorEyeY, radius, cursorPaint)
            canvas.drawCircle(cursorEyeX, cursorEyeY, radius + 4f, windowBorderPaint)
        }

        canvas.restore()
    }
}
