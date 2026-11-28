package com.example.inpainting

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import kotlin.math.max
import kotlin.math.min

class InpaintingManager(
    private val appContext: Context? = null,
    private val debugMode: Boolean = false
) {

    companion object {
        private const val TAG = "InpaintingManager"
        private const val DILATION_PX = 5
        private const val INPAINT_RADIUS = 3.0
        private const val ROI_PADDING = 8
        private const val MAX_ROI_DIM = 1024
    }

    private fun toast(msg: String) {
        val ctx = appContext ?: return
        Handler(Looper.getMainLooper()).post {
            try { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() } catch (_: Exception) {}
        }
    }

    private fun debugRedBoxes(source: Bitmap, rects: List<Rect>): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.RED
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        for (r in rects) canvas.drawRect(r, paint)
        return output
    }

    private fun buildTextMaskInRoi(
        grayRoi: Mat,
        maskRoi: Mat,
        localRect: org.opencv.core.Rect
    ) {
        var darkRoi: Mat? = null
        var brightRoi: Mat? = null
        var combinedRoi: Mat? = null

        try {
            val mean = Core.mean(grayRoi).`val`[0]
            val lowerThreshold = (mean - 50.0).coerceAtLeast(0.0)
            val upperThreshold = (mean + 50.0).coerceAtMost(255.0)

            darkRoi = Mat()
            brightRoi = Mat()
            Imgproc.threshold(grayRoi, darkRoi, lowerThreshold, 255.0, Imgproc.THRESH_BINARY_INV)
            Imgproc.threshold(grayRoi, brightRoi, upperThreshold, 255.0, Imgproc.THRESH_BINARY)

            combinedRoi = Mat()
            Core.bitwise_or(darkRoi, brightRoi, combinedRoi)

            val nonZero = Core.countNonZero(combinedRoi)
            val rectArea = localRect.width * localRect.height
            if (rectArea <= 0) return

            if (nonZero < (rectArea * 0.05)) {
                Imgproc.rectangle(
                    maskRoi,
                    localRect.tl(),
                    localRect.br(),
                    Scalar(255.0),
                    -1
                )
            } else {
                Core.bitwise_or(maskRoi, combinedRoi, maskRoi)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "buildTextMaskInRoi failed", e)
            try {
                Imgproc.rectangle(maskRoi, localRect.tl(), localRect.br(), Scalar(255.0), -1)
            } catch (_: Throwable) {}
        } finally {
            try { darkRoi?.release() } catch (_: Throwable) {}
            try { brightRoi?.release() } catch (_: Throwable) {}
            try { combinedRoi?.release() } catch (_: Throwable) {}
        }
    }

    fun inpaintMultiple(source: Bitmap, rects: List<Rect>): Bitmap {
        if (rects.isEmpty()) return source

        val startTime = System.currentTimeMillis()

        if (debugMode) {
            toast("DEBUG: ${rects.size} boxes")
            return debugRedBoxes(source, rects)
        }

        AnalyticsTracker.breadcrumb("Inpaint start: ${rects.size} boxes")

        val output = try {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to copy source bitmap", e)
            return source
        } ?: return source

        var inpaintSuccess = false
        var fallbackCount = 0
        var processed = 0

        for (rect in rects) {
            // FIX: catch exceptions AND treat `false` as failure, so fallback runs in both cases.
            val ok = try {
                inpaintSingleRoi(output, rect)
            } catch (e: Throwable) {
                Log.w(TAG, "ROI inpaint threw for $rect", e)
                false
            }

            if (ok) {
                inpaintSuccess = true
            } else {
                try {
                    fallbackFillRect(output, rect)
                    fallbackCount++
                } catch (e: Throwable) {
                    Log.w(TAG, "fallbackFillRect failed for $rect", e)
                }
            }
            processed++
        }

        AnalyticsTracker.trackFeatureSuccess(
            if (inpaintSuccess) "inpainting" else "inpainting_fallback",
            System.currentTimeMillis() - startTime,
            "rects=${rects.size}, processed=$processed, fallbacks=$fallbackCount"
        )

        return output
    }

    private fun fallbackFillRect(output: Bitmap, rect: Rect) {
        val padding = 6
        val l = max(0, rect.left - padding)
        val t = max(0, rect.top - padding)
        val r = min(output.width - 1, rect.right + padding)
        val b = min(output.height - 1, rect.bottom + padding)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0

        val stepY = max(1, (b - t) / 10)
        var y = t
        while (y <= b) {
            try {
                val px1 = output.getPixel(l, y)
                sumR += Color.red(px1); sumG += Color.green(px1); sumB += Color.blue(px1); count++
                val px2 = output.getPixel(r, y)
                sumR += Color.red(px2); sumG += Color.green(px2); sumB += Color.blue(px2); count++
            } catch (_: Throwable) {}
            y += stepY
        }

        val stepX = max(1, (r - l) / 10)
        var x = l
        while (x <= r) {
            try {
                val px1 = output.getPixel(x, t)
                sumR += Color.red(px1); sumG += Color.green(px1); sumB += Color.blue(px1); count++
                val px2 = output.getPixel(x, b)
                sumR += Color.red(px2); sumG += Color.green(px2); sumB += Color.blue(px2); count++
            } catch (_: Throwable) {}
            x += stepX
        }

        val fillColor = if (count > 0) {
            Color.rgb((sumR / count).toInt(), (sumG / count).toInt(), (sumB / count).toInt())
        } else Color.WHITE

        val canvas = Canvas(output)
        val paint = Paint().apply { color = fillColor }
        canvas.drawRect(rect, paint)
    }

    private fun inpaintSingleRoi(output: Bitmap, rect: Rect): Boolean {
        val imgW = output.width
        val imgH = output.height

        val roiLeft = max(0, rect.left - ROI_PADDING)
        val roiTop = max(0, rect.top - ROI_PADDING)
        val roiRight = min(imgW, rect.right + ROI_PADDING)
        val roiBottom = min(imgH, rect.bottom + ROI_PADDING)
        val roiW = roiRight - roiLeft
        val roiH = roiBottom - roiTop

        if (roiW < 8 || roiH < 8) return false
        if (roiW > MAX_ROI_DIM || roiH > MAX_ROI_DIM) {
            Log.w(TAG, "ROI too big: ${roiW}x${roiH}, skipping")
            return false
        }

        val roiBitmap = try {
            Bitmap.createBitmap(output, roiLeft, roiTop, roiW, roiH)
        } catch (e: Throwable) {
            Log.w(TAG, "Crop failed", e)
            return false
        }

        val nativeMats = mutableListOf<Mat>()
        try {
            val src = Mat().also { nativeMats.add(it) }
            Utils.bitmapToMat(roiBitmap, src)

            val rgb = Mat().also { nativeMats.add(it) }
            when (src.channels()) {
                4 -> Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
                3 -> src.copyTo(rgb)
                else -> Imgproc.cvtColor(src, rgb, Imgproc.COLOR_GRAY2RGB)
            }

            val gray = Mat().also { nativeMats.add(it) }
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)

            val mask = Mat.zeros(rgb.rows(), rgb.cols(), CvType.CV_8UC1).also { nativeMats.add(it) }

            val localX = (rect.left - roiLeft).coerceIn(0, rgb.cols() - 1)
            val localY = (rect.top - roiTop).coerceIn(0, rgb.rows() - 1)
            val localW = min(rect.width(), rgb.cols() - localX)
            val localH = min(rect.height(), rgb.rows() - localY)
            if (localW <= 1 || localH <= 1) return false

            val localRect = org.opencv.core.Rect(localX, localY, localW, localH)

            val grayForMask = gray.submat(localRect)
            val maskForRect = mask.submat(localRect)
            try {
                buildTextMaskInRoi(
                    grayForMask,
                    maskForRect,
                    org.opencv.core.Rect(0, 0, localW, localH)
                )
            } finally {
                try { grayForMask.release() } catch (_: Throwable) {}
                try { maskForRect.release() } catch (_: Throwable) {}
            }

            val maskPixels = Core.countNonZero(mask)
            if (maskPixels == 0) return false

            val kernelSize = (DILATION_PX * 2 + 1).toDouble()
            val kernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_ELLIPSE, Size(kernelSize, kernelSize)
            )
            try {
                Imgproc.dilate(mask, mask, kernel)
            } finally {
                kernel.release()
            }

            val dst = Mat().also { nativeMats.add(it) }
            Photo.inpaint(rgb, mask, dst, INPAINT_RADIUS, Photo.INPAINT_TELEA)

            val finalMat = Mat().also { nativeMats.add(it) }
            Imgproc.cvtColor(dst, finalMat, Imgproc.COLOR_RGB2RGBA)

            val resultRoi = Bitmap.createBitmap(finalMat.cols(), finalMat.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(finalMat, resultRoi)

            val canvas = Canvas(output)
            canvas.drawBitmap(resultRoi, roiLeft.toFloat(), roiTop.toFloat(), null)
            resultRoi.recycle()

            return true
        } catch (e: Throwable) {
            Log.w(TAG, "inpaintSingleRoi failed for $rect", e)
            return false
        } finally {
            try { roiBitmap.recycle() } catch (_: Throwable) {}
            for (mat in nativeMats) {
                try { mat.release() } catch (_: Throwable) {}
            }
            nativeMats.clear()
        }
    }

    fun inpaintText(source: Bitmap, textRect: Rect, radius: Double = INPAINT_RADIUS): Bitmap {
        return inpaintMultiple(source, listOf(textRect))
    }
}