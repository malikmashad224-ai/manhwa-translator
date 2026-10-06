package com.example.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.model.UserSettings
import com.example.analytics.AnalyticsTracker
import com.example.translation.FontSizeMatcher
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.UUID

class DialogueBoxDetector {

    companion object {
        private const val TAG = "DialogueBoxDetector"

        // Padding added around ML Kit's detected bounding box
        private const val RECT_PADDING = 8

        // Merge distance threshold (vertical pixels)
        private const val MERGE_VERTICAL_THRESHOLD = 10

        // Overlap threshold for duplicate detection (0..1)
        private const val DEDUP_OVERLAP_RATIO = 0.5f
    }

    private val koreanRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    private val chineseRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val japaneseRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private fun getRecognizer(language: Language) = when (language) {
        Language.KOREAN -> koreanRecognizer
        Language.CHINESE -> chineseRecognizer
        Language.JAPANESE -> japaneseRecognizer
        Language.AUTO -> koreanRecognizer // Default for manhwa
        else -> latinRecognizer
    }

    suspend fun detectDialogueBoxes(
        sourceBitmap: Bitmap,
        settings: UserSettings,
        cropRect: Rect? = null
    ): List<DialogueBox> {
        val startTime = System.currentTimeMillis()
        // ---- 1) Crop if needed ----
        val workingBitmap = if (cropRect != null) {
            val safeLeft = cropRect.left.coerceIn(0, sourceBitmap.width - 1)
            val safeTop = cropRect.top.coerceIn(0, sourceBitmap.height - 1)
            val safeWidth = (cropRect.width()).coerceIn(1, sourceBitmap.width - safeLeft)
            val safeHeight = (cropRect.height()).coerceIn(1, sourceBitmap.height - safeTop)
            Bitmap.createBitmap(sourceBitmap, safeLeft, safeTop, safeWidth, safeHeight)
        } else {
            sourceBitmap
        }

        // ---- 2) Pre-process (contrast + upscale) ----
        var processed = workingBitmap
        if (settings.enhanceContrast) {
            processed = BitmapUtils.enhanceContrast(processed)
        }
        if (settings.upscaleSmallText && (processed.width < 1080 || processed.height < 1920)) {
            processed = BitmapUtils.upscaleBitmap(processed, 1.5f)
        }

        val recognizer = getRecognizer(settings.sourceLanguage)

        // ---- 3) FIRST PASS: normal image ----
        val mlkitText: Text? = try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(processed, 0)))
        } catch (e: Exception) {
            Log.e(TAG, "Pass 1 failed", e)
            AnalyticsTracker.trackFeatureFail("ocr_detection", e.message ?: "unknown")
            null
        }

        // ---- 4) SECOND PASS: inverted image (white-on-dark text) ----
        val invertedText: Text? = try {
            val invertedBitmap = Bitmap.createBitmap(
                processed.width, processed.height, Bitmap.Config.ARGB_8888
            )
            val invCanvas = Canvas(invertedBitmap)
            val invPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val invMatrix = ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            ))
            invPaint.colorFilter = ColorMatrixColorFilter(invMatrix)
            invCanvas.drawBitmap(processed, 0f, 0f, invPaint)

            val result = Tasks.await(
                recognizer.process(InputImage.fromBitmap(invertedBitmap, 0))
            )
            invertedBitmap.recycle()
            result
        } catch (e: Exception) {
            Log.e(TAG, "Pass 2 (inverted) failed", e)
            AnalyticsTracker.trackFeatureFail("ocr_detection", e.message ?: "unknown")
            null
        }

        Log.d(TAG, "Pass 1 blocks: ${mlkitText?.textBlocks?.size ?: 0}")
        Log.d(TAG, "Pass 2 blocks: ${invertedText?.textBlocks?.size ?: 0}")

        // ---- 5) Coordinate mapping ----
        val scaleX = workingBitmap.width.toFloat() / processed.width.toFloat()
        val scaleY = workingBitmap.height.toFloat() / processed.height.toFloat()
        val offsetX = cropRect?.left ?: 0
        val offsetY = cropRect?.top ?: 0

        // ---- 6) Combine both passes with deduplication ----
        val allBlocks = mutableListOf<Pair<Text.TextBlock, Boolean>>()
        mlkitText?.let { for (b in it.textBlocks) allBlocks.add(b to false) }
        invertedText?.let { for (b in it.textBlocks) allBlocks.add(b to true) }

        val acceptedRects = mutableListOf<Rect>()
        val boxes = mutableListOf<DialogueBox>()

        for ((block, fromInverted) in allBlocks) {
            val text = block.text.trim()
            if (text.isBlank() || text.length < 1) continue

            val blockBox = block.boundingBox ?: continue

            // Map coordinates back to original screen space
            val left = (blockBox.left * scaleX).toInt() + offsetX
            val top = (blockBox.top * scaleY).toInt() + offsetY
            val right = (blockBox.right * scaleX).toInt() + offsetX
            val bottom = (blockBox.bottom * scaleY).toInt() + offsetY

            val paddedLeft = (left - RECT_PADDING).coerceAtLeast(0)
            val paddedTop = (top - RECT_PADDING).coerceAtLeast(0)
            val paddedRight = (right + RECT_PADDING).coerceAtMost(sourceBitmap.width)
            val paddedBottom = (bottom + RECT_PADDING).coerceAtMost(sourceBitmap.height)

            val fullRect = Rect(paddedLeft, paddedTop, paddedRight, paddedBottom)
            if (fullRect.width() <= 2 || fullRect.height() <= 2) continue

            // Skip if overlapping with an already-accepted box
            val isDuplicate = acceptedRects.any { existing ->
                computeOverlapRatio(existing, fullRect) > DEDUP_OVERLAP_RATIO
            }
            if (isDuplicate) continue

            acceptedRects.add(fullRect)

            // ---- Sample colors ----
            val bgColor = if (settings.maskOriginalText) {
                BitmapUtils.sampleBackgroundColor(sourceBitmap, fullRect)
            } else {
                android.graphics.Color.WHITE
            }
            val textColor = BitmapUtils.sampleTextColor(sourceBitmap, fullRect, bgColor)

            // ---- Language + font size ----
            val detected = Language.detectFromText(text)
            val estimatedFontPx = FontSizeMatcher.estimateOriginalFontSizePx(fullRect, text)

            boxes.add(
                DialogueBox(
                    id = UUID.randomUUID().toString(),
                    rect = fullRect,
                    originalText = text,
                    translatedText = "",
                    sourceLanguage = settings.sourceLanguage,
                    detectedLanguage = if (detected == Language.AUTO) Language.KOREAN else detected,
                    backgroundColor = bgColor,
                    textColor = textColor,
                    cornerRadius = if (fromInverted) 8f else 20f,
                    originalFontSizePx = estimatedFontPx
                )
            )
        }

        Log.d(TAG, "Total boxes after dedup: ${boxes.size}")

        AnalyticsTracker.trackFeatureSuccess(
            "ocr_detection",
            System.currentTimeMillis() - startTime,
            "${boxes.size} boxes"
        )

        return mergeAdjacentBoxes(boxes)
    }

    /**
     * Compute the overlap ratio between two rectangles.
     * 0.0 = no overlap, 1.0 = full overlap
     */
    private fun computeOverlapRatio(a: Rect, b: Rect): Float {
        val overlapLeft = Math.max(a.left, b.left)
        val overlapTop = Math.max(a.top, b.top)
        val overlapRight = Math.min(a.right, b.right)
        val overlapBottom = Math.min(a.bottom, b.bottom)

        if (overlapRight <= overlapLeft || overlapBottom <= overlapTop) return 0f

        val overlapArea = (overlapRight - overlapLeft).toLong() *
                (overlapBottom - overlapTop).toLong()
        val smallerArea = Math.min(
            a.width().toLong() * a.height().toLong(),
            b.width().toLong() * b.height().toLong()
        )
        if (smallerArea <= 0L) return 0f
        return (overlapArea.toFloat() / smallerArea.toFloat()).coerceIn(0f, 1f)
    }

    private fun mergeAdjacentBoxes(boxes: List<DialogueBox>): List<DialogueBox> {
        if (boxes.size <= 1) return boxes

        val result = mutableListOf<DialogueBox>()
        val sorted = boxes.sortedWith(compareBy({ it.rect.top }, { it.rect.left })).toMutableList()

        while (sorted.isNotEmpty()) {
            var current = sorted.removeAt(0)
            var merged = true

            while (merged) {
                merged = false
                val it = sorted.iterator()
                while (it.hasNext()) {
                    val other = it.next()
                    val verticalDistance = other.rect.top - current.rect.bottom
                    val horizontalOverlap = Math.max(
                        0,
                        Math.min(current.rect.right, other.rect.right) -
                                Math.max(current.rect.left, other.rect.left)
                    )

                    // Merge if lines are vertically close (speech bubble lines)
                    // IMPORTANT: threshold is small so webpage paragraphs don't merge
                    if (verticalDistance in -MERGE_VERTICAL_THRESHOLD..MERGE_VERTICAL_THRESHOLD &&
                        horizontalOverlap > 20
                    ) {
                        val mergedRect = Rect(
                            Math.min(current.rect.left, other.rect.left),
                            Math.min(current.rect.top, other.rect.top),
                            Math.max(current.rect.right, other.rect.right),
                            Math.max(current.rect.bottom, other.rect.bottom)
                        )
                        val mergedText = "${current.originalText}\n${other.originalText}"
                        current = current.copy(
                            rect = mergedRect,
                            originalText = mergedText,
                            originalFontSizePx = FontSizeMatcher
                                .estimateOriginalFontSizePx(mergedRect, mergedText)
                        )
                        it.remove()
                        merged = true
                        break
                    }
                }
            }
            result.add(current)
        }

        return result
    }

    /**
     * Checks if a region has high color variance (artwork rather than speech bubble).
     */
    private fun isColorfulRegion(
        bitmap: android.graphics.Bitmap,
        rect: android.graphics.Rect,
        threshold: Int = 100
    ): Boolean {
        if (rect.width() <= 0 || rect.height() <= 0) return false

        // Smaller regions are more likely to be artwork fragments
        val effectiveThreshold = if (rect.width() < 150 || rect.height() < 60) {
            threshold - 20
        } else {
            threshold
        }

        val stepX = (rect.width() / 8).coerceAtLeast(1)
        val stepY = (rect.height() / 8).coerceAtLeast(1)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var count = 0

        val rValues = mutableListOf<Int>()
        val gValues = mutableListOf<Int>()
        val bValues = mutableListOf<Int>()

        for (y in rect.top until rect.bottom step stepY) {
            if (y >= bitmap.height) break
            for (x in rect.left until rect.right step stepX) {
                if (x >= bitmap.width) break
                val pixel = bitmap.getPixel(x, y)
                val r = android.graphics.Color.red(pixel)
                val g = android.graphics.Color.green(pixel)
                val b = android.graphics.Color.blue(pixel)
                rValues.add(r)
                gValues.add(g)
                bValues.add(b)
                sumR += r
                sumG += g
                sumB += b
                count++
            }
        }

        if (count == 0) return false

        val meanR = sumR / count
        val meanG = sumG / count
        val meanB = sumB / count

        var varSum = 0.0
        for (i in 0 until count) {
            val dr = rValues[i] - meanR
            val dg = gValues[i] - meanG
            val db = bValues[i] - meanB
            varSum += (dr * dr + dg * dg + db * db) / 3.0
        }

        val variance = Math.sqrt(varSum / count).toInt()
        return variance > effectiveThreshold
    }
}