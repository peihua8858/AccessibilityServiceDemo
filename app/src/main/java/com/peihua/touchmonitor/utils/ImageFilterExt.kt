package com.peihua.touchmonitor.utils

import android.graphics.Bitmap
import kotlin.math.roundToInt
import kotlin.math.sqrt

// 逐像素实现，替代 jp.co.cyberagent.android:gpuimage。
// gpuimage 带的 libyuv-decoder.so 只按 4KB 页对齐，16KB 页设备上 dlopen 会失败，
// 而这两个滤镜本身只是普通卷积，不需要 GL。算法与 GPUImage 的 shader 一致。

private const val LUMA_R = 0.2125f
private const val LUMA_G = 0.7154f
private const val LUMA_B = 0.0721f

/**
 * 像素化：block 见方的块内取平均色。
 */
fun Bitmap.pixelate(block: Int): Bitmap {
    val size = block.coerceAtLeast(1)
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    // 一次只装一个块行的像素，整幅照片不会额外占用几十 MB
    val src = IntArray(size * width)
    val line = IntArray(width)
    var top = 0
    while (top < height) {
        val rows = minOf(size, height - top)
        getPixels(src, 0, width, 0, top, width, rows)
        var left = 0
        while (left < width) {
            val cols = minOf(size, width - left)
            var alpha = 0
            var red = 0
            var green = 0
            var blue = 0
            for (row in 0 until rows) {
                val base = row * width
                for (col in 0 until cols) {
                    val c = src[base + left + col]
                    alpha += c ushr 24
                    red += (c shr 16) and 0xFF
                    green += (c shr 8) and 0xFF
                    blue += c and 0xFF
                }
            }
            val count = rows * cols
            val color = ((alpha / count) shl 24) or ((red / count) shl 16) or
                    ((green / count) shl 8) or (blue / count)
            for (col in 0 until cols) line[left + col] = color
            left += cols
        }
        for (row in 0 until rows) out.setPixels(line, 0, width, 0, top + row, width, 1)
        top += rows
    }
    return out
}

/**
 * 素描：灰度 + Sobel 边缘，白底黑线。
 */
fun Bitmap.toSketch(): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    // 环形缓冲只留上、中、下三行亮度，行号取模复用槽位
    val lumaRows = Array(3) { FloatArray(width) }
    val loadedRow = intArrayOf(-1, -1, -1)
    val argb = IntArray(width)
    val line = IntArray(width)

    fun lumaOf(row: Int): FloatArray {
        val y = row.coerceIn(0, height - 1)
        val slot = y % 3
        if (loadedRow[slot] != y) {
            getPixels(argb, 0, width, 0, y, width, 1)
            val luma = lumaRows[slot]
            for (x in 0 until width) {
                val c = argb[x]
                luma[x] = (((c shr 16) and 0xFF) * LUMA_R + ((c shr 8) and 0xFF) * LUMA_G +
                        (c and 0xFF) * LUMA_B) / 255f
            }
            loadedRow[slot] = y
        }
        return lumaRows[slot]
    }

    for (y in 0 until height) {
        val prev = lumaOf(y - 1)
        val cur = lumaOf(y)
        val next = lumaOf(y + 1)
        for (x in 0 until width) {
            val xm = if (x == 0) 0 else x - 1
            val xp = if (x == width - 1) x else x + 1
            val h = (next[xm] + 2f * next[x] + next[xp]) - (prev[xm] + 2f * prev[x] + prev[xp])
            val v = (prev[xp] + 2f * cur[xp] + next[xp]) - (prev[xm] + 2f * cur[xm] + next[xm])
            val gray = ((1f - sqrt(h * h + v * v)) * 255f).roundToInt().coerceIn(0, 255)
            line[x] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
        }
        out.setPixels(line, 0, width, 0, y, width, 1)
    }
    return out
}
