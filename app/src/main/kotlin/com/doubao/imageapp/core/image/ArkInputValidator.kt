package com.doubao.imageapp.core.image

import java.util.Locale

/**
 * Ark 图生图输入约束（默认值与接口契约 §1 一致）。
 */
data class ArkInputLimits(
  val maxBytes: Long = 10L * 1024 * 1024,
  val minSidePx: Int = 14,
  val minAspect: Double = 1.0 / 16,
  val maxAspect: Double = 16.0,
  val maxTotalPixels: Long = 36_000_000,
  val allowedMime: Set<String> = setOf("image/jpeg", "image/png"),
)

/**
 * 上传前的兜底校验：把「文件体积 / 短边 / 宽高比 / 总像素 / 格式」逐项对照 Ark 的限制。
 *
 * 纯逻辑、无平台依赖，可在 JVM 单测里直接跑。
 */
object ArkInputValidator {

  /**
   * 返回所有违规项的中文描述；空列表表示通过。
   *
   * 顺序固定为：格式 → 文件体积 → 短边 → 宽高比 → 总像素，便于 UI 逐条展示。
   */
  fun problems(
    size: SizeSpec,
    byteCount: Long,
    mime: String,
    limits: ArkInputLimits = ArkInputLimits(),
  ): List<String> {
    val problems = mutableListOf<String>()

    val normalizedMime = mime.trim().lowercase(Locale.US)
    val allowed = limits.allowedMime.asSequence()
      .map { it.trim().lowercase(Locale.US) }
      .filter { it.isNotEmpty() }
      .toSet()
    if (normalizedMime !in allowed) {
      val shown = if (normalizedMime.isEmpty()) "（空）" else normalizedMime
      problems += "不支持的图片格式：$shown，仅支持 ${allowed.sorted().joinToString("、")}"
    }

    if (byteCount <= 0L) {
      problems += "图片内容为空（0 字节）"
    } else if (byteCount > limits.maxBytes) {
      problems += "文件体积 ${formatBytes(byteCount)} 超过上限 ${formatBytes(limits.maxBytes)}"
    }

    if (!size.isValid) {
      problems += "图片尺寸非法：$size"
      return problems
    }

    if (size.shortSide < limits.minSidePx) {
      problems += "短边 ${size.shortSide}px 小于最小要求 ${limits.minSidePx}px"
    }

    val aspect = size.aspect
    if (aspect < limits.minAspect || aspect > limits.maxAspect) {
      problems += "宽高比 ${formatAspect(aspect)} 超出允许范围 " +
        "[${formatAspect(limits.minAspect)}, ${formatAspect(limits.maxAspect)}]"
    }

    if (size.pixels > limits.maxTotalPixels) {
      problems += "总像素 ${formatPixels(size.pixels)} 超过上限 ${formatPixels(limits.maxTotalPixels)}"
    }

    return problems
  }

  /** 是否全部通过（等价于 [problems] 返回空列表）。 */
  fun isValid(
    size: SizeSpec,
    byteCount: Long,
    mime: String,
    limits: ArkInputLimits = ArkInputLimits(),
  ): Boolean = problems(size, byteCount, mime, limits).isEmpty()

  private fun formatBytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
  }

  private fun formatPixels(pixels: Long): String = String.format(Locale.US, "%,d", pixels)

  private fun formatAspect(aspect: Double): String = when {
    aspect.isNaN() || aspect.isInfinite() -> aspect.toString()
    aspect >= 1.0 -> String.format(Locale.US, "%.2f:1", aspect)
    else -> String.format(Locale.US, "1:%.2f", 1.0 / aspect)
  }
}
