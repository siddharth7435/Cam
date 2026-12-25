package com.aether.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Computational photography pipeline for AETHER.
 *
 * Design constraints (Snapdragon 732G / 6 GB RAM):
 *  - Full-resolution frames are never decoded when a direct JPEG path exists
 *    (108 MP mode saves HAL bytes untouched).
 *  - Multi-frame modes decode one frame at a time into a streaming
 *    accumulator, so peak memory is bounded by working resolution, not by
 *    frame count.
 *  - Alignment is a bounded integer-translation search on a tiny grayscale
 *    proxy; merging is either exposure-weighted (HDR bracket) or robust
 *    mean with outlier down-weighting (night/stack, motion tolerant).
 *
 * Nothing here invents detail: sharpening is a conservative unsharp mask,
 * denoising is a gentle blur blend, and extreme-zoom enhancement is always
 * labelled as enhancement in EXIF/file naming by the caller.
 */
object ProcessingEngine {

    data class MergeOptions(
        val shadowGamma: Float = 1f,
        val contrast: Float = 1f,
        val denoise: Boolean = false,
        val sharpen: Float = 0f
    )

    /** Header-only dimension read (safe even for 108 MP JPEGs). */
    fun jpegDimensions(bytes: ByteArray): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.outWidth to opts.outHeight
        } else null
    }

    /** Decode a JPEG to an upright bitmap capped at [maxLongEdge] px. */
    fun decodeUpright(bytes: ByteArray, maxLongEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxLongEdge) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null

        // Apply EXIF orientation so merged output is upright in sensor terms.
        val degrees = try {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
        if (degrees != 0) {
            val m = Matrix().apply { postRotate(degrees.toFloat()) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }

        val longEdge = maxOf(bmp.width, bmp.height)
        if (longEdge > maxLongEdge) {
            val scale = maxLongEdge.toFloat() / longEdge.toFloat()
            val nw = (bmp.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (bmp.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        return bmp
    }

    private fun luminanceArray(bmp: Bitmap, smallW: Int, smallH: Int): IntArray {
        val scaled = Bitmap.createScaledBitmap(bmp, smallW, smallH, true)
        val px = IntArray(smallW * smallH)
        scaled.getPixels(px, 0, smallW, 0, 0, smallW, smallH)
        if (scaled !== bmp) scaled.recycle()
        val lum = IntArray(px.size)
        for (i in px.indices) {
            val p = px[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            lum[i] = (77 * r + 150 * g + 29 * b) shr 8
        }
        return lum
    }

    /**
     * Integer translation of [target] relative to [reference] (dx, dy in
     * full-resolution pixels), estimated by brute-force SAD search on a
     * 160px-wide grayscale proxy. Bounded to ±12 proxy px (~±7% of width).
     */
    fun estimateShift(reference: Bitmap, target: Bitmap): IntArray {
        val smallW = 160
        val aspect = reference.height.toFloat() / reference.width.toFloat().coerceAtLeast(1f)
        val smallH = (smallW * aspect).toInt().coerceIn(48, 240)
        val ref = luminanceArray(reference, smallW, smallH)
        val tgt = luminanceArray(target, smallW, smallH)

        var bestDx = 0
        var bestDy = 0
        var bestScore = Long.MAX_VALUE
        val range = 12
        for (dy in -range..range) {
            for (dx in -range..range) {
                var score = 0L
                var count = 0
                var y = 0
                while (y < smallH) {
                    val ty = y + dy
                    if (ty in 0 until smallH) {
                        var x = 0
                        val refRow = y * smallW
                        val tgtRow = ty * smallW
                        while (x < smallW) {
                            val tx = x + dx
                            if (tx in 0 until smallW) {
                                score += abs(ref[refRow + x] - tgt[tgtRow + tx])
                                count++
                            }
                            x += 3
                        }
                    }
                    y += 3
                }
                if (count > 0 && score < bestScore) {
                    bestScore = score
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        val scaleX = reference.width.toFloat() / smallW.toFloat()
        val scaleY = reference.height.toFloat() / smallH.toFloat()
        return intArrayOf((bestDx * scaleX).roundToInt(), (bestDy * scaleY).roundToInt())
    }

    /**
     * Merge [frameBytes] into one bitmap.
     * @param evStops exposure of each frame in EV relative to base (HDR
     * bracket), or null/zeros for a same-exposure noise-reducing stack.
     * Frames are decoded sequentially; only the accumulator and one frame
     * are resident at a time.
     */
    fun mergeFrames(
        frameBytes: List<ByteArray>,
        evStops: List<Float>?,
        maxLongEdge: Int,
        options: MergeOptions
    ): Bitmap? {
        if (frameBytes.isEmpty()) return null
        val bracket = evStops != null && evStops.any { it != 0f }

        val first = decodeUpright(frameBytes[0], maxLongEdge) ?: return null
        val w = first.width
        val h = first.height
        val n = w * h
        val sum = FloatArray(n * 3)
        val wsum = FloatArray(n)
        val buffer = IntArray(n)

        fun accumulate(bmp: Bitmap, ev: Float, isFirst: Boolean, shiftX: Int, shiftY: Int) {
            bmp.getPixels(buffer, 0, w, 0, 0, w, h)
            val norm = if (bracket) (2.0.pow(-ev.toDouble())).toFloat() else 1f

            // Per-frame luminance weight lookup (HDR) keeps the pixel loop cheap.
            val weightLut = if (bracket) {
                FloatArray(256) { lumByte ->
                    val adj = (lumByte / 255f) * norm
                    val d = adj - 0.45f
                    maxOf(exp(-(d * d) / (2 * 0.16 * 0.16)).toFloat(), 0.02f)
                }
            } else null

            for (y in 0 until h) {
                val sy = y - shiftY
                if (sy < 0 || sy >= h) continue
                val dstRow = y * w
                val srcRow = sy * w
                for (x in 0 until w) {
                    val sx = x - shiftX
                    if (sx < 0 || sx >= w) continue
                    val p = buffer[srcRow + sx]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val lumByte = (299 * r + 587 * g + 114 * b) / 1000

                    val weight: Float = when {
                        weightLut != null -> weightLut[lumByte]
                        isFirst -> 1f
                        else -> {
                            val idx = dstRow + x
                            val ws = wsum[idx]
                            if (ws <= 0f) {
                                1f
                            } else {
                                val i3 = idx * 3
                                val meanLumByte = ((sum[i3] * 0.299f + sum[i3 + 1] * 0.587f +
                                    sum[i3 + 2] * 0.114f) / ws).toInt()
                                val diff = abs(meanLumByte - lumByte) / 255f
                                1f / (1f + diff * 6f) // motion/outlier down-weighting
                            }
                        }
                    }

                    val idx = dstRow + x
                    val i3 = idx * 3
                    sum[i3] += r * norm * weight
                    sum[i3 + 1] += g * norm * weight
                    sum[i3 + 2] += b * norm * weight
                    wsum[idx] += weight
                }
            }
        }

        accumulate(first, evStops?.getOrElse(0) { 0f } ?: 0f, isFirst = true, shiftX = 0, shiftY = 0)

        for (k in 1 until frameBytes.size) {
            val bmp = decodeUpright(frameBytes[k], maxLongEdge) ?: continue
            // Frames may decode to slightly different dims if sources differ; force match.
            val frame = if (bmp.width == w && bmp.height == h) {
                bmp
            } else {
                val s = Bitmap.createScaledBitmap(bmp, w, h, true)
                if (s !== bmp) bmp.recycle()
                s
            }
            val shift = estimateShift(first, frame)
            accumulate(frame, evStops?.getOrElse(k) { 0f } ?: 0f, isFirst = false, shiftX = shift[0], shiftY = shift[1])
            frame.recycle()
        }
        first.recycle()

        // Write back with optional point curve (shadow gamma + contrast).
        val out = IntArray(n)
        val gamma = options.shadowGamma
        val contrast = options.contrast
        val curved = gamma != 1f || contrast != 1f
        fun curve(v: Float): Int {
            var x = (v / 255f).coerceIn(0f, 1f)
            if (curved) {
                if (gamma != 1f) x = x.toDouble().pow(gamma.toDouble()).toFloat()
                if (contrast != 1f) x = ((x - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
            }
            return (x * 255f).roundToInt().coerceIn(0, 255)
        }
        for (i in 0 until n) {
            val ws = wsum[i]
            if (ws <= 0f) {
                out[i] = 0xFF000000.toInt()
            } else {
                val i3 = i * 3
                val r = curve(sum[i3] / ws)
                val g = curve(sum[i3 + 1] / ws)
                val b = curve(sum[i3 + 2] / ws)
                out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        var result = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        if (options.denoise) {
            val d = gentleDenoise(result)
            result.recycle()
            result = d
        }
        if (options.sharpen > 0f) {
            val s = unsharp(result, options.sharpen)
            result.recycle()
            result = s
        }
        return result
    }

    /** 3×3 box blur (returns a new bitmap). */
    fun boxBlur(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        val out = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (y in 0 until h) {
            val y0 = maxOf(0, y - 1) * w
            val y1 = y * w
            val y2 = minOf(h - 1, y + 1) * w
            for (x in 0 until w) {
                val x0 = maxOf(0, x - 1)
                val x1 = x
                val x2 = minOf(w - 1, x + 1)
                var r = 0; var g = 0; var b = 0
                val rows = intArrayOf(y0, y1, y2)
                val cols = intArrayOf(x0, x1, x2)
                for (row in rows) for (col in cols) {
                    val p = px[row + col]
                    r += (p shr 16) and 0xFF
                    g += (p shr 8) and 0xFF
                    b += p and 0xFF
                }
                val idx = y1 + x1
                out[idx] = (0xFF shl 24) or ((r / 9) shl 16) or ((g / 9) shl 8) or (b / 9)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Conservative unsharp mask. Returns a new bitmap; caller recycles [src] if done with it. */
    fun unsharp(src: Bitmap, amount: Float): Bitmap {
        val w = src.width
        val h = src.height
        val blur1 = boxBlur(src)
        val blur2 = boxBlur(blur1)
        blur1.recycle()
        val px = IntArray(w * h)
        val bl = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        blur2.getPixels(bl, 0, w, 0, 0, w, h)
        blur2.recycle()
        val out = IntArray(w * h)
        for (i in px.indices) {
            fun ch(a: Int, shift: Int) = ((a shr shift) and 0xFF).toFloat()
            val r = (ch(px[i], 16) + (ch(px[i], 16) - ch(bl[i], 16)) * amount).roundToInt().coerceIn(0, 255)
            val g = (ch(px[i], 8) + (ch(px[i], 8) - ch(bl[i], 8)) * amount).roundToInt().coerceIn(0, 255)
            val b = (ch(px[i], 0) + (ch(px[i], 0) - ch(bl[i], 0)) * amount).roundToInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Blend with a blurred copy to tame luminance noise without smearing further. */
    fun gentleDenoise(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val blurred = boxBlur(src)
        val px = IntArray(w * h)
        val bl = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        blurred.getPixels(bl, 0, w, 0, 0, w, h)
        blurred.recycle()
        val out = IntArray(w * h)
        for (i in px.indices) {
            fun blend(shift: Int): Int {
                val a = (px[i] shr shift) and 0xFF
                val b = (bl[i] shr shift) and 0xFF
                return ((a * 0.45f) + (b * 0.55f)).roundToInt().coerceIn(0, 255)
            }
            out[i] = (0xFF shl 24) or (blend(16) shl 16) or (blend(8) shl 8) or blend(0)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
