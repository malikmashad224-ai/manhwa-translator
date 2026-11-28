package com.example.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.example.analytics.AnalyticsTracker
import com.example.model.DialogueBox
import com.example.model.Language
import com.example.model.UserSettings
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

class DialogueBoxDetector {

    companion object {
        private const val TAG = "DialogueBoxDetector"

        /** Small padding around the merged paragraph rect (px). */
        private const val RECT_PADDING = 4

        /** Lines shorter than this are UI noise / artwork fragments. */
        private const val MIN_LINE_HEIGHT_PX = 12

        /** Two lines belong to one paragraph if the gap is <= this x the smaller line height. */
        private const val MAX_GAP_FACTOR = 0.65f

        /** Required horizontal overlap, relative to the narrower line. */
        private const val MIN_H_OVERLAP = 0.5f

        /** Lines with very different heights are different text styles (title vs body). */
        private const val MAX_HEIGHT_RATIO = 1.6f

        /** ML Kit line box height -> font size in px. */
        private const val FONT_FROM_LINE_HEIGHT = 0.88f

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
        Language.AUTO -> koreanRecognizer // default for manhwa
        else -> latinRecognizer
    }

    private data class OcrLine(val text: String, val rect: Rect)

    suspend fun detectDialogueBoxes(
        sourceBitmap: Bitmap,
        settings: UserSettings,
        cropRect: Rect? = null
    ): List<DialogueBox> {
        val startTime = System.currentTimeMillis()
        val temps = mutableListOf<Bitmap>()

        // ---- 1) Crop if needed ----
        val workingBitmap = if (cropRect != null) {
            val safeLeft = cropRect.left.coerceIn(0, sourceBitmap.width - 1)
            val safeTop = cropRect.top.coerceIn(0, sourceBitmap.height - 1)
            val safeWidth = cropRect.width().coerceIn(1, sourceBitmap.width - safeLeft)
            val safeHeight = cropRect.height().coerceIn(1, sourceBitmap.height - safeTop)
            Bitmap.createBitmap(sourceBitmap, safeLeft, safeTop, safeWidth, safeHeight)
                .also { temps.add(it) }
        } else {
            sourceBitmap
        }

        // ---- 2) Pre-process ----
        var processed = workingBitmap
        if (settings.enhanceContrast) {
            processed = BitmapUtils.enhanceContrast(processed).also { temps.add(it) }
        }
        if (settings.upscaleSmallText && (processed.width < 1080 || processed.height < 1920)) {
            processed = BitmapUtils.upscaleBitmap(processed, 1.5f).also { temps.add(it) }
        }

        val recognizer = getRecognizer(settings.sourceLanguage)

        // ---- 3) Pass 1: normal image ----
        val normalText: Text? = try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(processed, 0)))
        } catch (e: Exception) {
            Log.e(TAG, "Pass 1 failed", e)
            AnalyticsTracker.trackFeatureFail("ocr_detection", e.message ?: "unknown")
            null
        }

        // ---- 4) Pass 2: inverted image (light text on dark) ----
        val invertedText: Text? = try {
            val inv = Bitmap.createBitmap(processed.width, processed.height, Bitmap.Config.ARGB_8888)
            val invPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(
                    ColorMatrix(
                        floatArrayOf(
                            -1f, 0f, 0f, 0f, 255f,
                            0f, -1f, 0f, 0f, 255f,
                            0f, 0f, -1f, 0f, 255f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            Canvas(inv).drawBitmap(processed, 0f, 0f, invPaint)
            val r = Tasks.await(recognizer.process(InputImage.fromBitmap(inv, 0)))
            inv.recycle()
            r
        } catch (e: Exception) {
            Log.e(TAG, "Pass 2 (inverted) failed", e)
            null
        }

        // ---- 5) Coordinate mapping (computed BEFORE recycling temp bitmaps) ----
        val scaleX = workingBitmap.width.toFloat() / processed.width.toFloat()
        val scaleY = workingBitmap.height.toFloat() / processed.height.toFloat()
        val offsetX = cropRect?.left ?: 0
        val offsetY = cropRect?.top ?: 0
        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height

        for (b in temps) {
            if (b !== sourceBitmap) try { b.recycle() } catch (_: Throwable) {}
        }

        // ---- 6) Collect LINES from both passes, de-duplicated ----
        val lines = mutableListOf<OcrLine>()
        fun collect(t: Text?) {
            if (t == null) return
            for (block in t.textBlocks) for (line in block.lines) {
                val txt = line.text.trim()
                if (txt.isEmpty() || txt.none { it.isLetter() }) continue // skip numbers / symbols
                val bb = line.boundingBox ?: continue
                val rect = Rect(
                    ((bb.left * scaleX).toInt() + offsetX).coerceIn(0, srcW),
                    ((bb.top * scaleY).toInt() + offsetY).coerceIn(0, srcH),
                    ((bb.right * scaleX).toInt() + offsetX).coerceIn(0, srcW),
                    ((bb.bottom * scaleY).toInt() + offsetY).coerceIn(0, srcH)
                )
                if (rect.height() < MIN_LINE_HEIGHT_PX || rect.width() < 4) continue
                if (lines.any { overlapRatio(it.rect, rect) > DEDUP_OVERLAP_RATIO }) continue
                lines.add(OcrLine(txt, rect))
            }
        }
        collect(normalText)
        collect(invertedText)

        Log.d(TAG, "Lines after dedup: ${lines.size}")

        // ---- 7) Group lines into paragraphs ----
        val groups = groupLines(lines)

        // ---- 8) Build DialogueBoxes ----
        val boxes = mutableListOf<DialogueBox>()
        for (group in groups) {
            val ordered = group.sortedWith(compareBy({ it.rect.top }, { it.rect.left }))
            val text = ordered.joinToString(" ") { it.text }.trim()
            if (text.length == 1 && text[0].code < 0x2E80) continue // lone Latin char

            val union = Rect(ordered[0].rect)
            for (l in ordered) union.union(l.rect)
            val padded = Rect(
                (union.left - RECT_PADDING).coerceAtLeast(0),
                (union.top - RECT_PADDING).coerceAtLeast(0),
                (union.right + RECT_PADDING).coerceAtMost(srcW),
                (union.bottom + RECT_PADDING).coerceAtMost(srcH)
            )
            if (padded.width() <= 2 || padded.height() <= 2) continue

            val detected = Language.detectFromText(text)
            if (isAlreadyTarget(text, detected, settings)) continue

            val heights = ordered.map { it.rect.height() }.sorted()
            val medianLineH = heights[heights.size / 2]
            val fontPx = (medianLineH * FONT_FROM_LINE_HEIGHT).coerceIn(8f, 96f)

            val bgColor = if (settings.maskOriginalText) {
                BitmapUtils.sampleBackgroundColor(sourceBitmap, padded)
            } else {
                android.graphics.Color.WHITE
            }
            val textColor = BitmapUtils.sampleTextColor(sourceBitmap, padded, bgColor)

            boxes.add(
                DialogueBox(
                    id = UUID.randomUUID().toString(),
                    rect = padded,
                    originalText = text,
                    translatedText = "",
                    sourceLanguage = settings.sourceLanguage,
                    detectedLanguage = if (detected == Language.AUTO) Language.KOREAN else detected,
                    backgroundColor = bgColor,
                    textColor = textColor,
                    cornerRadius = 16f,
                    originalFontSizePx = fontPx
                )
            )
        }

        Log.d(TAG, "Paragraph boxes: ${boxes.size}")
        AnalyticsTracker.trackFeatureSuccess(
            "ocr_detection",
            System.currentTimeMillis() - startTime,
            "${boxes.size} boxes"
        )
        return boxes
    }

    // ------------------------------------------------------------------
    // Grouping
    // ------------------------------------------------------------------

    private fun groupLines(lines: List<OcrLine>): List<List<OcrLine>> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedWith(compareBy({ it.rect.top }, { it.rect.left }))
        val parent = IntArray(sorted.size) { it }

        fun find(x: Int): Int {
            var a = x
            while (parent[a] != a) {
                parent[a] = parent[parent[a]]
                a = parent[a]
            }
            return a
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        for (i in sorted.indices) {
            val a = sorted[i].rect
            for (j in i + 1 until sorted.size) {
                val b = sorted[j].rect
                if (b.top > a.bottom + a.height()) break // sorted by top: nothing further can join
                if (shouldJoin(a, b)) union(i, j)
            }
        }

        val map = LinkedHashMap<Int, MutableList<OcrLine>>()
        for (i in sorted.indices) map.getOrPut(find(i)) { mutableListOf() }.add(sorted[i])
        return map.values.toList()
    }

    /** [a] starts at or above [b]. True if b looks like the next line of the same paragraph. */
    private fun shouldJoin(a: Rect, b: Rect): Boolean {
        val hMin = min(a.height(), b.height()).toFloat()
        val hMax = max(a.height(), b.height()).toFloat()
        if (hMax / hMin > MAX_HEIGHT_RATIO) return false

        val gap = b.top - a.bottom
        if (gap > hMin * MAX_GAP_FACTOR) return false

        // Same row (side by side) is NOT the next line
        val vOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (vOverlap > hMin * 0.5f) return false

        val hOverlap = min(a.right, b.right) - max(a.left, b.left)
        if (hOverlap <= 0) return false
        val narrower = min(a.width(), b.width()).toFloat()
        return hOverlap / narrower >= MIN_H_OVERLAP
    }

    // ------------------------------------------------------------------
    // Filters
    // ------------------------------------------------------------------

    private fun isAlreadyTarget(text: String, detected: Language, settings: UserSettings): Boolean {
        val target = settings.targetLanguage
        if (target == Language.AUTO) return false
        if (detected != Language.AUTO && detected == target) return true

        // Latin text (badges like "EN", brand names) when translating a CJK page to English
        if (target == Language.ENGLISH && isMostlyLatin(text)) {
            val src = settings.sourceLanguage
            if (src == Language.AUTO || src == Language.KOREAN ||
                src == Language.CHINESE || src == Language.JAPANESE || src == Language.ENGLISH
            ) return true
        }
        return false
    }

    private fun isMostlyLatin(text: String): Boolean {
        var letters = 0
        var latin = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            letters++
            val c = ch.code
            if ((c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) || c in 0x00C0..0x024F) latin++
        }
        return letters > 0 && latin.toFloat() / letters >= 0.8f
    }

    private fun overlapRatio(a: Rect, b: Rect): Float {
        val l = max(a.left, b.left)
        val t = max(a.top, b.top)
        val r = min(a.right, b.right)
        val bt = min(a.bottom, b.bottom)
        if (r <= l || bt <= t) return 0f
        val inter = (r - l).toLong() * (bt - t).toLong()
        val smaller = min(
            a.width().toLong() * a.height().toLong(),
            b.width().toLong() * b.height().toLong()
        )
        if (smaller <= 0L) return 0f
        return (inter.toFloat() / smaller.toFloat()).coerceIn(0f, 1f)
    }
}