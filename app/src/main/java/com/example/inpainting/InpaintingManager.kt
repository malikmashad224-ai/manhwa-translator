package com.example.inpainting

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.example.analytics.AnalyticsTracker
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo

class InpaintingManager(
    private val appContext: Context? = null
) {

    companion object {
        private const val TAG = "InpaintingManager"
        private const val DILATION_PX = 6
        private const val INPAINT_RADIUS = 6.0
    }

    private fun toast(msg: String) {
        val ctx = appContext ?: return
        Handler(Looper.getMainLooper()).post {
            try {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }
    }

    /**
     * Aggressive fallback: if mask build fails for any reason, use the 
     * full rectangle as mask.
     */
    private fun buildTextMask(
        grayscale: Mat,
        rect: org.opencv.core.Rect,
        mask: Mat
    ) {
        try {
            val roi = grayscale.submat(rect)
            val mean = Core.mean(roi).`val`[0]
            roi.release()

            val lowerThreshold = (mean - 65.0).coerceAtLeast(0.0)
            val upperThreshold = (mean + 65.0).coerceAtMost(255.0)

            val darkMask = Mat()
            val brightMask = Mat()
            Imgproc.threshold(grayscale, darkMask, lowerThreshold, 255.0, Imgproc.THRESH_BINARY_INV)
            Imgproc.threshold(grayscale, brightMask, upperThreshold, 255.0, Imgproc.THRESH_BINARY)
            Core.bitwise_or(darkMask, brightMask, darkMask)

            val rectMask = Mat.zeros(mask.rows(), mask.cols(), CvType.CV_8UC1)
            Imgproc.rectangle(rectMask, rect, Scalar(255.0), -1)
            Core.bitwise_and(darkMask, rectMask, mask)

            val nonZero = Core.countNonZero(mask)
            val rectArea = rect.width * rect.height
            if (nonZero < (rectArea * 0.30)) {
                Imgproc.rectangle(mask, rect, Scalar(0.0), -1)
                Imgproc.rectangle(mask, rect, Scalar(255.0), -1)
            }

            darkMask.release()
            brightMask.release()
            rectMask.release()
        } catch (e: Throwable) {
            Log.e(TAG, "buildTextMask failed (Throwable)", e)
            com.example.analytics.AnalyticsTracker.trackError("InpaintingManager", e)
            try {
                Imgproc.rectangle(mask, rect, Scalar(255.0), -1)
            } catch (_: Throwable) {}
        }
    }

    /**
     * Sample average color from a border around the rect.
     */
    private fun sampleSurroundColor(rgb: Mat, rect: org.opencv.core.Rect): Scalar {
        try {
            val pad = 4
            val x = rect.x
            val y = rect.y
            val w = rect.width
            val h = rect.height

            val left = (x - pad).coerceAtLeast(0)
            val top = (y - pad).coerceAtLeast(0)
            val right = (x + w + pad).coerceAtMost(rgb.cols() - 1)
            val bottom = (y + h + pad).coerceAtMost(rgb.rows() - 1)

            if (right - left <= 4 || bottom - top <= 4) {
                return Scalar(255.0, 255.0, 255.0)
            }

            val samples = mutableListOf<DoubleArray>()
            val step = 4

            for (px in left until right step step) {
                try { rgb.get(top, px)?.let { samples.add(it) } } catch (_: Throwable) {}
                try { rgb.get(bottom, px)?.let { samples.add(it) } } catch (_: Throwable) {}
            }
            for (py in top until bottom step step) {
                try { rgb.get(py, left)?.let { samples.add(it) } } catch (_: Throwable) {}
                try { rgb.get(py, right)?.let { samples.add(it) } } catch (_: Throwable) {}
            }

            if (samples.isEmpty()) return Scalar(255.0, 255.0, 255.0)

            val avgB = samples.map { it[0] }.average()
            val avgG = samples.map { it[1] }.average()
            val avgR = samples.map { it[2] }.average()
            return Scalar(avgB, avgG, avgR)
        } catch (e: Throwable) {
            Log.w(TAG, "sampleSurroundColor failed", e)
            com.example.analytics.AnalyticsTracker.trackError("InpaintingManager", e)
            return Scalar(255.0, 255.0, 255.0)
        }
    }

    fun inpaintMultiple(source: Bitmap, rects: List<Rect>): Bitmap {
        if (rects.isEmpty()) return source

        val startTime = System.currentTimeMillis()
        AnalyticsTracker.breadcrumb("Inpaint start: ${rects.size} boxes")
        toast("START (${rects.size} boxes)")

        return try {
            val src = Mat()
            Utils.bitmapToMat(source, src)

            val rgb = Mat()
            if (src.channels() == 4) {
                Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
            } else {
                src.copyTo(rgb)
            }

            val mask = Mat.zeros(rgb.rows(), rgb.cols(), CvType.CV_8UC1)
            val grayFull = Mat()
            Imgproc.cvtColor(rgb, grayFull, Imgproc.COLOR_RGB2GRAY)

            for (r in rects) {
                val left = r.left.coerceIn(0, rgb.cols() - 1)
                val top = r.top.coerceIn(0, rgb.rows() - 1)
                val right = r.right.coerceIn(left + 1, rgb.cols())
                val bottom = r.bottom.coerceIn(top + 1, rgb.rows())
                val w = right - left
                val h = bottom - top
                if (w <= 0 || h <= 0) continue
                val rect = org.opencv.core.Rect(left, top, w, h)
                buildTextMask(grayFull, rect, mask)
            }

            grayFull.release()

            // Force full rect if still empty
            val totalNonZero = Core.countNonZero(mask)
            if (totalNonZero == 0) {
                toast("Mask empty → full rects")
                for (r in rects) {
                    val left = r.left.coerceIn(0, rgb.cols() - 1)
                    val top = r.top.coerceIn(0, rgb.rows() - 1)
                    val right = r.right.coerceIn(left + 1, rgb.cols())
                    val bottom = r.bottom.coerceIn(top + 1, rgb.rows())
                    val w = right - left
                    val h = bottom - top
                    if (w <= 0 || h <= 0) continue
                    val rect = org.opencv.core.Rect(left, top, w, h)
                    Imgproc.rectangle(mask, rect, Scalar(255.0), -1)
                }
            }

            // Dilate
            val kernel1 = Imgproc.getStructuringElement(
                Imgproc.MORPH_ELLIPSE,
                Size((DILATION_PX * 2 + 1).toDouble(), (DILATION_PX * 2 + 1).toDouble())
            )
            Imgproc.dilate(mask, mask, kernel1)
            kernel1.release()

            val kernel2 = Imgproc.getStructuringElement(
                Imgproc.MORPH_ELLIPSE,
                Size((DILATION_PX * 2 + 3).toDouble(), (DILATION_PX * 2 + 3).toDouble())
            )
            Imgproc.dilate(mask, mask, kernel2)
            kernel2.release()

            val maskPixels = Core.countNonZero(mask)
            com.example.analytics.AnalyticsTracker.breadcrumb("Mask: $maskPixels px")
            toast("Mask: $maskPixels px")

            // Try OpenCV inpaint
            var inpaintSuccess = false
            val dst = Mat()
            try {
                Photo.inpaint(rgb, mask, dst, INPAINT_RADIUS, Photo.INPAINT_TELEA)
                val diff = Core.norm(rgb, dst, Core.NORM_L1)
                if (diff > 500.0) {
                    inpaintSuccess = true
                    toast("TELEA OK")
                } else {
                    toast("TELEA no-op")
                }
            } catch (e: Throwable) {
                Log.e(TAG, "TELEA failed", e)
                com.example.analytics.AnalyticsTracker.trackError("InpaintingManager", e)
                toast("TELEA failed: ${e.javaClass.simpleName}")
                try { dst.release() } catch (_: Throwable) {}
            }

            // Always save original to release native memory
            val outputMat: Mat = if (inpaintSuccess) {
                try {
                    src.release()
                    rgb.release()
                    mask.release()

                    val finalMat = Mat()
                    Imgproc.cvtColor(dst, finalMat, Imgproc.COLOR_RGB2RGBA)
                    val result = Bitmap.createBitmap(
                        finalMat.cols(), finalMat.rows(), Bitmap.Config.ARGB_8888
                    )
                    Utils.matToBitmap(finalMat, result)
                    finalMat.release()
                    dst.release()
                    toast("OpenCV DONE")
                    AnalyticsTracker.trackFeatureSuccess(
                        "inpainting",
                        System.currentTimeMillis() - startTime,
                        "mask=$maskPixels px"
                    )
                    return result
                } catch (e: Throwable) {
                    Log.e(TAG, "post-inpaint failed", e)
                    com.example.analytics.AnalyticsTracker.trackError("InpaintingManager", e)
                    toast("post-inpaint failed")
                    // Fall through to solid fill
                    rgb
                }
            } else {
                rgb
            }

            // ---- SOLID FILL FALLBACK ----
            toast("Using SOLID FILL")
            val solidDst = Mat()
            outputMat.copyTo(solidDst)

            var filled = 0
            for (r in rects) {
                val left = r.left.coerceIn(0, solidDst.cols() - 1)
                val top = r.top.coerceIn(0, solidDst.rows() - 1)
                val right = r.right.coerceIn(left + 1, solidDst.cols())
                val bottom = r.bottom.coerceIn(top + 1, solidDst.rows())
                val w = right - left
                val h = bottom - top
                if (w <= 0 || h <= 0) continue
                val rect = org.opencv.core.Rect(left, top, w, h)
                val color = sampleSurroundColor(outputMat, rect)
                Imgproc.rectangle(solidDst, rect, color, -1)
                filled++
            }
            toast("Filled $filled rects")

            val finalMat = Mat()
            Imgproc.cvtColor(solidDst, finalMat, Imgproc.COLOR_RGB2RGBA)
            val result = Bitmap.createBitmap(
                finalMat.cols(), finalMat.rows(), Bitmap.Config.ARGB_8888
            )
            Utils.matToBitmap(finalMat, result)

            try { src.release() } catch (_: Throwable) {}
            try { rgb.release() } catch (_: Throwable) {}
            try { mask.release() } catch (_: Throwable) {}
            try { solidDst.release() } catch (_: Throwable) {}
            try { finalMat.release() } catch (_: Throwable) {}

            toast("SOLID FILL DONE")
            AnalyticsTracker.trackFeatureSuccess(
                "inpainting_fallback",
                System.currentTimeMillis() - startTime,
                "solid fill"
            )
            result
        } catch (e: Throwable) {
            Log.e(TAG, "CRASH", e)
            com.example.analytics.AnalyticsTracker.trackError("InpaintingManager", e)
            AnalyticsTracker.trackFeatureFail(
                "inpainting",
                e.message ?: "unknown"
            )
            toast("CRASH: ${e.javaClass.simpleName}")
            source
        }
    }

    fun inpaintText(source: Bitmap, textRect: Rect, radius: Double = INPAINT_RADIUS): Bitmap {
        return inpaintMultiple(source, listOf(textRect))
    }
}