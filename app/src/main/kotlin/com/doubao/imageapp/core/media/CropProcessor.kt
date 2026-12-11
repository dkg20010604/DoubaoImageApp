package com.doubao.imageapp.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 归一化裁切框（0..1，相对于原图） */
data class CropRect(
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
) {
  val width: Float get() = right - left
  val height: Float get() = bottom - top

  fun clamped(): CropRect {
    val l = left.coerceIn(0f, 1f)
    val t = top.coerceIn(0f, 1f)
    val r = right.coerceIn(0f, 1f)
    val b = bottom.coerceIn(0f, 1f)
    return if (r - l < 0.02f || b - t < 0.02f) FULL else CropRect(min(l, r), min(t, b), max(l, r), max(t, b))
  }

  companion object {
    val FULL = CropRect(0f, 0f, 1f, 1f)
  }
}

/** 处理结果：编码字节 + 实际尺寸 + 使用的质量 + 真实 MIME */
data class RenderedBytes(
  val bytes: ByteArray,
  val width: Int,
  val height: Int,
  val quality: Int,
  val mime: String = "image/jpeg",
)

/**
 * 裁切 + 缩放 + 编码，全程内存完成，不产生任何临时文件。
 *
 * 解码时按「裁切后需要的长边」反推 inSampleSize，避免把一张超大原图整块解出来：
 * 需要 decodedLong >= targetLong / 最小裁切比例，否则裁完就糊了。
 */
class CropProcessor(private val context: Context) {

  /** 供裁切界面显示：长边压到 [maxSide] 的小图（只用于预览，不参与上传） */
  suspend fun loadPreview(uri: Uri, maxSide: Int = 1600): Bitmap = withContext(Dispatchers.IO) {
    val bounds = readBounds(uri)
    val sample = max(1, floorPow2(max(bounds.first, bounds.second) / maxSide))
    decodeSampled(uri, sample, Bitmap.Config.ARGB_8888)
  }

  /**
   * 按裁切框生成上传用的参考图：
   * 1) 计算需要的最小裁切边长 → 反推 inSampleSize
   * 2) 解码 → 裁切
   * 3) 缩放：[targetWidth]/[targetHeight] 都 >0 时**精确**缩放到该尺寸（允许放大，
   *    用于参考图与出图同尺寸）；否则等比缩到 [targetLongSide]（绝不放大），两边向下对齐到 [align]
   * 4) 编码：[outputPng] = true 时用 PNG 无损编码（保留 Alpha），否则 JPEG 质量阶梯；
   *    两者都压到 [maxBytes] 以内
   *
   * [outputPng] 仅用于 `background=transparent`：官方要求输入恰好一张带 alpha 的 PNG，
   * 且不能有任何 JPEG 损失（压缩会破坏透明区域的边缘）。
   */
  suspend fun render(
    uri: Uri,
    rect: CropRect,
    rotationDegrees: Float = 0f,
    targetLongSide: Int,
    align: Int = 16,
    maxBytes: Long = 3_000_000L,
    targetWidth: Int = 0,
    targetHeight: Int = 0,
    outputPng: Boolean = false,
  ): RenderedBytes = withContext(Dispatchers.IO) {
    val crop = rect.clamped()
    val (srcW, srcH) = readBounds(uri)
    val exactSize = targetWidth > 0 && targetHeight > 0

    // 裁切后至少需要多少像素，才不会放大（精确尺寸模式按目标长边反推）
    val needLong = (maxOf(targetLongSide, targetWidth, targetHeight) / min(crop.width, crop.height))
      .roundToInt().coerceAtLeast(1)
    val sample = max(1, floorPow2(max(srcW, srcH) / needLong))

    var bitmap = decodeSampled(uri, sample, Bitmap.Config.ARGB_8888)
    bitmap = rotate(bitmap, rotationDegrees)
    try {
      val x = (crop.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
      val y = (crop.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
      val w = (crop.width * bitmap.width).roundToInt().coerceIn(1, bitmap.width - x)
      val h = (crop.height * bitmap.height).roundToInt().coerceIn(1, bitmap.height - y)

      val cropped = if (x == 0 && y == 0 && w == bitmap.width && h == bitmap.height) {
        bitmap
      } else {
        Bitmap.createBitmap(bitmap, x, y, w, h).also {
          if (it !== bitmap) bitmap.recycle()
        }
      }

      val scaled = if (exactSize) {
        scaleToExact(cropped, targetWidth, targetHeight)
      } else {
        scaleToLongSide(cropped, targetLongSide, align)
      }
      encodeAdaptive(scaled, maxBytes, outputPng)
    } finally {
      if (!bitmap.isRecycled) bitmap.recycle()
    }
  }

  /**
   * 旋转任意角度，返回**新位图**。
   *
   * 重要：**不回收传入的位图**（所有权在调用方）。之前这里 recycle 过输入，
   * 而调用方传的正是它自己长期持有的基础预览图，导致第二次旋转就画到已回收的 bitmap 上崩溃。
   */
  fun rotate(bitmap: Bitmap, degrees: Float): Bitmap {
    require(!bitmap.isRecycled) { "旋转的源位图已被回收" }
    val d = ((degrees % 360f) + 360f) % 360f
    if (kotlin.math.abs(d) < 0.01f) {
      // 不旋转也要返回独立副本，避免调用方误以为拿到了新对象
      return bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
    }
    val matrix = android.graphics.Matrix().apply { postRotate(d) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
  }

  // ------------------------------------------------------------------ 内部

  private fun readBounds(uri: Uri): Pair<Int, Int> {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    require(opts.outWidth > 0 && opts.outHeight > 0) { "无法读取图片尺寸" }
    return opts.outWidth to opts.outHeight
  }

  private fun decodeSampled(uri: Uri, sample: Int, config: Bitmap.Config): Bitmap {
    val opts = BitmapFactory.Options().apply {
      inSampleSize = sample
      inPreferredConfig = config
    }
    return context.contentResolver.openInputStream(uri)?.use {
      BitmapFactory.decodeStream(it, null, opts)
    } ?: throw IllegalStateException("图片解码失败")
  }

  private fun floorPow2(value: Int): Int {
    if (value <= 1) return 1
    var s = 1
    while (s * 2 <= value) s *= 2
    return s
  }

  /** 等比缩到长边 = target（不放大），并对齐；已小于目标则只做对齐 */
  private fun scaleToLongSide(src: Bitmap, targetLongSide: Int, align: Int): Bitmap {
    val longSide = max(src.width, src.height)
    var scale = if (longSide > targetLongSide) targetLongSide.toDouble() / longSide else 1.0
    var w = (src.width * scale).roundToInt()
    var h = (src.height * scale).roundToInt()
    if (align > 1) {
      w = (w / align) * align
      h = (h / align) * align
      if (w < align) w = align
      if (h < align) h = align
    }
    return if (w == src.width && h == src.height) src else {
      Bitmap.createScaledBitmap(src, w, h, true).also { if (it !== src) src.recycle() }
    }
  }

  /** 精确缩放到目标宽高（允许放大小图，用于参考图与出图同尺寸） */
  private fun scaleToExact(src: Bitmap, width: Int, height: Int): Bitmap =
    if (src.width == width && src.height == height) src
    else Bitmap.createScaledBitmap(src, width, height, true).also {
      if (it !== src) src.recycle()
    }

  private fun encodeAdaptive(bitmap: Bitmap, maxBytes: Long, outputPng: Boolean): RenderedBytes =
    if (outputPng) encodePngAdaptive(bitmap, maxBytes) else encodeJpegAdaptive(bitmap, maxBytes)

  /** JPEG：质量阶梯压到 [maxBytes] 以内（参考图放大后像素量翻数倍，多给几档低质量兜底） */
  private fun encodeJpegAdaptive(bitmap: Bitmap, maxBytes: Long): RenderedBytes {
    val qualities = intArrayOf(92, 86, 80, 74, 68, 60, 52)
    var best: RenderedBytes? = null
    try {
      for (q in qualities) {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
        val bytes = out.toByteArray()
        val candidate = RenderedBytes(bytes, bitmap.width, bitmap.height, q)
        if (best == null) best = candidate
        if (bytes.size <= maxBytes) return candidate
      }
      return best!!
    } finally {
      if (!bitmap.isRecycled) bitmap.recycle()
    }
  }

  /**
   * PNG：无损、保留 Alpha（透明背景唯一允许的编码）。
   * PNG 没有质量参数，参考图放大到出图档位后可能远超厂商 10MB 输入上限，
   * 只能等比缩小尺寸（16 对齐、保持比例）逐级重试，最多 6 档。
   */
  private fun encodePngAdaptive(bitmap: Bitmap, maxBytes: Long): RenderedBytes {
    var current = bitmap
    var owned = false
    try {
      for (step in 0 until 6) {
        val out = ByteArrayOutputStream()
        current.compress(Bitmap.CompressFormat.PNG, 100, out)
        val bytes = out.toByteArray()
        val w = max(16, (current.width * 0.82).roundToInt() / 16 * 16)
        val h = max(16, (current.height * 0.82).roundToInt() / 16 * 16)
        if (bytes.size <= maxBytes || (w == current.width && h == current.height)) {
          return RenderedBytes(bytes, current.width, current.height, 100, "image/png")
        }
        val smaller = Bitmap.createScaledBitmap(current, w, h, true)
        if (owned) current.recycle()
        current = smaller
        owned = true
      }
      val out = ByteArrayOutputStream()
      current.compress(Bitmap.CompressFormat.PNG, 100, out)
      return RenderedBytes(out.toByteArray(), current.width, current.height, 100, "image/png")
    } finally {
      if (owned && !current.isRecycled) current.recycle()
      if (!bitmap.isRecycled) bitmap.recycle()
    }
  }
}
