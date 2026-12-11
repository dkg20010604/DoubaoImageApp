package com.doubao.imageapp.core.image

/**
 * 图片尺寸（单位：像素）。
 *
 * 只描述「多少乘多少」，不持有任何像素数据；不依赖平台 API，可在纯 JVM 单测里使用。
 */
data class SizeSpec(val width: Int, val height: Int) {

  /** 总像素数（宽 × 高）。 */
  val pixels: Long
    get() = width.toLong() * height.toLong()

  /** 宽高比 = 宽 / 高；高度为 0 时返回 [Double.POSITIVE_INFINITY]。 */
  val aspect: Double
    get() = if (height == 0) Double.POSITIVE_INFINITY else width.toDouble() / height.toDouble()

  /** 宽高是否都为正数。 */
  val isValid: Boolean
    get() = width > 0 && height > 0

  /** 长边长度。 */
  val longSide: Int
    get() = maxOf(width, height)

  /** 短边长度。 */
  val shortSide: Int
    get() = minOf(width, height)

  /** 宽高是否都是 [align] 的整数倍（[align] ≤ 1 时恒为 true）。 */
  fun isAlignedTo(align: Int): Boolean {
    val a = maxOf(1, align)
    return width % a == 0 && height % a == 0
  }

  override fun toString(): String = "${width}x$height"
}

/** 缩放决策的结果类型。 */
enum class ResizeOutcome {
  /** 原图已满足约束，保持原尺寸。 */
  KEPT,

  /** 需要缩放（或仅需对齐）到目标尺寸。 */
  RESIZED,

  /** 宽高比超出允许范围，拒绝处理。 */
  REJECTED_ASPECT,
}

/**
 * 缩放策略。
 *
 * @param limitPixels 总像素上限（默认 800 万，Ark 图生图输入约束）
 * @param align 目标宽高必须是的整数倍（默认 16）
 * @param minAspect / @param maxAspect 允许的宽高比区间（双向判定）
 * @param alwaysAlign 为 true 时即使像素未超限也强制对齐
 * @param maxAspectTolerance 等比误差上限（0.005 = 0.5%）
 */
data class ResizePolicy(
  val limitPixels: Long = 8_000_000,
  val align: Int = 16,
  val minAspect: Double = 1.0 / 16,
  val maxAspect: Double = 16.0,
  val alwaysAlign: Boolean = false,
  val maxAspectTolerance: Double = 0.005,
)

/**
 * 一次缩放决策。
 *
 * [target] 在 [ResizeOutcome.KEPT] / [ResizeOutcome.REJECTED_ASPECT] 时恒等于 [source]。
 */
data class ResizeDecision(
  val source: SizeSpec,
  val target: SizeSpec,
  val outcome: ResizeOutcome,
  val reason: String = "",
)
