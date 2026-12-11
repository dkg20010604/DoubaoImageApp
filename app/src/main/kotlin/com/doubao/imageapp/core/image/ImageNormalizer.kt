package com.doubao.imageapp.core.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 归一化后的图片结果。 */
data class NormalizedImage(
  val bytes: ByteArray,
  val width: Int,
  val height: Int,
  val mime: String,
  val jpegQuality: Int,
  val decision: ResizeDecision,
  val elapsedMs: Long,
) {

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is NormalizedImage) return false
    return bytes.contentEquals(other.bytes) &&
      width == other.width &&
      height == other.height &&
      mime == other.mime &&
      jpegQuality == other.jpegQuality &&
      decision == other.decision &&
      elapsedMs == other.elapsedMs
  }

  override fun hashCode(): Int {
    var result = bytes.contentHashCode()
    result = 31 * result + width
    result = 31 * result + height
    result = 31 * result + mime.hashCode()
    result = 31 * result + jpegQuality
    result = 31 * result + decision.hashCode()
    result = 31 * result + elapsedMs.hashCode()
    return result
  }

  override fun toString(): String =
    "NormalizedImage(${width}x$height, ${bytes.size} bytes, $mime q=$jpegQuality, ${elapsedMs}ms)"
}

/**
 * 图片归一化：读取尺寸 → 规划目标尺寸 → 按目标尺寸解码 → 编码为 JPEG。
 *
 * 三个入口共用同一套「解码 + JPEG 质量阶梯 + OOM 降档」实现（[renderTo]）：
 * - [normalize]：按 [ResizePolicy] 规划目标（8MP + 16 对齐）；
 * - [normalizeTo]：**按调用方给的目标尺寸原样落地**，不再做任何规划/夹取/对齐
 *   （配合 [ResizePlanner.planForLongSide] 按模型档位精确出图）；
 * - [makePreview]：长边缩到指定值，喂给文本模型。
 *
 * 硬约束：
 * - **不写任何临时文件**（不碰 cacheDir / filesDir / temp），全流程在内存里完成；
 * - 解码后立刻 `recycle()`，不把 Bitmap 留在外面；
 * - `OutOfMemoryError` 时目标尺寸 × 0.85 降档重试一次（对齐的目标保持对齐）；
 * - API 28+ 用 [ImageDecoder] + `setTargetSize` 直接解到目标尺寸（HEIC 也走这条）；
 *   API 26–27 用 [BitmapFactory] + `inSampleSize` 采样后 `createScaledBitmap`，
 *   再按 EXIF 方向手动旋转。
 *
 * 坐标系说明：`ImageDecoder` 会自动应用 EXIF 旋转，因此**目标尺寸在编码坐标系里给**；
 * 旋转 90°/270° 时输出宽高互换（像素数不变），
 * 返回的 [NormalizedImage.width] / [NormalizedImage.height] 恒为**实际解码输出**的尺寸。
 */
class ImageNormalizer(private val context: Context) {

  /**
   * 读取图片尺寸（编码坐标系，未应用 EXIF 旋转）。
   *
   * 只做 head 解析（`inJustDecodeBounds`），不分配像素内存。
   */
  suspend fun sourceSize(uri: Uri): SizeSpec = withContext(Dispatchers.IO) { readEncodedSize(uri) }

  /**
   * 按 [policy] 归一化：超限则缩放到 16 对齐且不超上限的尺寸，然后按质量阶梯压到
   * [maxJpegBytes] 以内。
   *
   * 实现上是「算目标 → 交给 [normalizeTo] 落地」，只是把 decision 换回规划结果
   * （这样 reason 里保留了像素上限、等比误差等细节）。
   *
   * @throws IllegalArgumentException 宽高比超出 [policy] 允许范围（[ResizeOutcome.REJECTED_ASPECT]）
   * @throws IOException 无法读取或解码图片
   */
  suspend fun normalize(
    uri: Uri,
    policy: ResizePolicy = ResizePolicy(),
    maxJpegBytes: Long = 3_000_000,
  ): NormalizedImage {
    val source = sourceSize(uri)
    val decision = ResizePlanner.plan(source, policy)
    require(decision.outcome != ResizeOutcome.REJECTED_ASPECT) { decision.reason }
    return normalizeTo(uri, decision.target, maxJpegBytes).copy(decision = decision)
  }

  /**
   * 直接按给定目标尺寸解码并编码（不再做规划/夹取）。
   *
   * 供调用方用 [ResizePlanner.planForLongSide] 算好目标后精确落地，避免「policy 反推」
   * 带来的对齐抖动。传进来的 [target] 会**原样**交给解码器（只校验宽高为正），
   * 不会因为超过 8MP 或不是 16 的倍数被改写。
   *
   * `decision` 是合成出来的：[ResizeDecision.source] 取原图尺寸、[ResizeDecision.target]
   * 就是 [target]、`target == source` 时 [ResizeOutcome.KEPT] 否则 [ResizeOutcome.RESIZED]。
   *
   * EXIF 旋转 90°/270° 时实际输出宽高会与 [target] 互换，
   * [NormalizedImage.width] / [NormalizedImage.height] 报实际值。
   *
   * @throws IllegalArgumentException [target] 宽高不是正数
   * @throws IOException 无法读取或解码图片
   */
  suspend fun normalizeTo(
    uri: Uri,
    target: SizeSpec,
    maxJpegBytes: Long = 3_000_000,
  ): NormalizedImage = withContext(Dispatchers.IO) {
    val decodeTarget = sanitizeTarget(target)
    val startedAt = SystemClock.elapsedRealtime()
    val source = readEncodedSize(uri)
    val decision = decisionForTarget(source, decodeTarget)
    try {
      renderTo(uri, decodeTarget, decision, maxJpegBytes, startedAt)
    } catch (oom: OutOfMemoryError) {
      val relaxed = relaxTarget(decodeTarget)
      renderTo(uri, relaxed, decisionForTarget(source, relaxed, REASON_OOM_RETRY), maxJpegBytes, startedAt)
    }
  }

  /**
   * 生成预览图：长边缩到 [longSide]（默认 1280），用于喂给文本模型做提示词增强。
   *
   * 长边不超过 [longSide] 时原图直接编码，不做放大。
   */
  suspend fun makePreview(uri: Uri, longSide: Int = 1280): NormalizedImage {
    val source = sourceSize(uri)
    val target = ResizePlanner.planForLongSide(source, longSide, align = 1)
    val reason = if (target == source) {
      "长边 ${source.longSide} 不超过预览上限 $longSide，保持原尺寸"
    } else {
      "预览图：长边缩放至 ${target.longSide}"
    }
    return normalizeTo(uri, target, PREVIEW_MAX_BYTES)
      .copy(decision = decisionForTarget(source, target, reason))
  }

  // ---------------------------------------------------------------- 内部实现

  /**
   * 唯一的「解码 → 压平 alpha → JPEG 质量阶梯 → recycle」实现，三个入口共用。
   *
   * 宽高报的是解码后 Bitmap 的实际尺寸（EXIF 旋转时可能与 [target] 互换）。
   */
  private fun renderTo(
    uri: Uri,
    target: SizeSpec,
    decision: ResizeDecision,
    maxJpegBytes: Long,
    startedAt: Long,
  ): NormalizedImage {
    var bitmap = decodeToTarget(uri, target)
    try {
      bitmap = flattenAlpha(bitmap)
      val encoded = encodeJpeg(bitmap, maxJpegBytes)
      return NormalizedImage(
        bytes = encoded.bytes,
        width = bitmap.width,
        height = bitmap.height,
        mime = MIME_JPEG,
        jpegQuality = encoded.quality,
        decision = decision,
        elapsedMs = SystemClock.elapsedRealtime() - startedAt,
      )
    } finally {
      if (!bitmap.isRecycled) bitmap.recycle()
    }
  }

  /** OOM 降档：目标尺寸 × 0.85；原本 16 对齐的目标保持 16 对齐。 */
  private fun relaxTarget(target: SizeSpec): SizeSpec {
    val align = if (target.isAlignedTo(16)) 16 else 1
    fun side(value: Int): Int {
      val scaled = (value * OOM_RETRY_FACTOR).toInt()
      return maxOf(align, (scaled / align) * align)
    }
    return SizeSpec(side(target.width), side(target.height))
  }


  private fun readEncodedSize(uri: Uri): SizeSpec {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) {
      throw IOException("无法读取图片尺寸（可能不是受支持的图片格式）：$uri")
    }
    return SizeSpec(options.outWidth, options.outHeight)
  }

  private fun decodeToTarget(uri: Uri, target: SizeSpec): Bitmap {
    val safe = SizeSpec(maxOf(1, target.width), maxOf(1, target.height))
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      decodeWithImageDecoder(uri, safe)
    } else {
      decodeWithBitmapFactory(uri, safe)
    }
  }

  /** API 28+：直接解码到目标尺寸，省内存；EXIF 方向由平台处理。 */
  private fun decodeWithImageDecoder(uri: Uri, target: SizeSpec): Bitmap {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
      decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      decoder.isMutableRequired = false
      decoder.setTargetSize(target.width, target.height)
    }
  }

  /** API 26–27：采样解码 + 缩放 + 手动按 EXIF 旋转。 */
  private fun decodeWithBitmapFactory(uri: Uri, target: SizeSpec): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
    val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, target.width, target.height)

    val options = BitmapFactory.Options().apply {
      inSampleSize = sample
      inPreferredConfig = Bitmap.Config.ARGB_8888
      inScaled = false
    }
    val decoded = openStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
      ?: throw IOException("无法解码图片：$uri")

    val scaled = if (decoded.width == target.width && decoded.height == target.height) {
      decoded
    } else {
      Bitmap.createScaledBitmap(decoded, target.width, target.height, true).also {
        if (it !== decoded) decoded.recycle()
      }
    }
    return applyExifOrientation(uri, scaled)
  }

  private fun calculateSampleSize(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
  ): Int {
    if (sourceWidth <= 0 || sourceHeight <= 0) return 1
    var sample = 1
    while (sourceWidth / (sample * 2) >= targetWidth && sourceHeight / (sample * 2) >= targetHeight) {
      sample *= 2
    }
    return sample
  }

  private fun readOrientation(uri: Uri): Int = try {
    openStream(uri).use {
      ExifInterface(it).getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL,
      )
    }
  } catch (e: IOException) {
    ExifInterface.ORIENTATION_NORMAL
  } catch (e: RuntimeException) {
    ExifInterface.ORIENTATION_NORMAL
  }

  private fun applyExifOrientation(uri: Uri, bitmap: Bitmap): Bitmap {
    val orientation = readOrientation(uri)
    val matrix = Matrix()
    when (orientation) {
      ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
      ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
      ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
        matrix.setRotate(180f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_TRANSPOSE -> {
        matrix.setRotate(90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
      ExifInterface.ORIENTATION_TRANSVERSE -> {
        matrix.setRotate(-90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
      else -> return bitmap
    }
    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (rotated !== bitmap) bitmap.recycle()
    return rotated
  }

  /** 带透明通道的图（PNG/HEIC alpha）先铺白底，避免 JPEG 编码后透出黑色。 */
  private fun flattenAlpha(bitmap: Bitmap): Bitmap {
    if (!bitmap.hasAlpha()) return bitmap
    val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(flattened)
    canvas.drawColor(Color.WHITE)
    canvas.drawBitmap(bitmap, 0f, 0f, null)
    bitmap.recycle()
    return flattened
  }

  private fun encodeJpeg(bitmap: Bitmap, maxBytes: Long): EncodedImage {
    var smallest: EncodedImage? = null
    for (quality in JPEG_QUALITIES) {
      val out = ByteArrayOutputStream()
      if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
        throw IOException("JPEG 编码失败")
      }
      val candidate = EncodedImage(out.toByteArray(), quality)
      smallest = candidate
      if (candidate.bytes.size <= maxBytes) return candidate
    }
    return smallest ?: throw IOException("JPEG 编码失败")
  }

  private fun openStream(uri: Uri): InputStream =
    context.contentResolver.openInputStream(uri) ?: throw IOException("无法打开图片：$uri")

  private class EncodedImage(val bytes: ByteArray, val quality: Int)

  private companion object {
    const val MIME_JPEG = "image/jpeg"
    const val OOM_RETRY_FACTOR = 0.85
    const val PREVIEW_MAX_BYTES = 1_500_000L
    val JPEG_QUALITIES = intArrayOf(92, 85, 78, 70)
  }
}

/** [ImageNormalizer.normalizeTo] 的默认 reason。 */
internal const val REASON_TARGET_DECODE = "按指定目标尺寸解码"

private const val REASON_OOM_RETRY = "按指定目标尺寸解码（内存不足，降档重试）"

/**
 * 校验并**原样**返回调用方给的目标尺寸。
 *
 * [ImageNormalizer.normalizeTo] 直接把返回值交给解码器，因此这里绝不能做任何
 * 夹取/对齐/像素上限修正（那会破坏调用方按模型档位算好的尺寸）。
 */
internal fun sanitizeTarget(target: SizeSpec): SizeSpec {
  require(target.isValid) { "目标尺寸非法：$target" }
  return target
}

/** 为「按指定尺寸解码」合成一个 decision：[SizeSpec] 相同则 KEPT，否则 RESIZED。 */
internal fun decisionForTarget(
  source: SizeSpec,
  target: SizeSpec,
  reason: String = REASON_TARGET_DECODE,
): ResizeDecision = ResizeDecision(
  source = source,
  target = target,
  outcome = if (target == source) ResizeOutcome.KEPT else ResizeOutcome.RESIZED,
  reason = reason,
)
