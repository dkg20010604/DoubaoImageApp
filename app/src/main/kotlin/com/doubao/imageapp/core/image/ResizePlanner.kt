package com.doubao.imageapp.core.image

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 纯算法层的缩放规划器：给定原图尺寸，给出符合「总像素上限 + 两边对齐 + 等比误差」的目标尺寸。
 *
 * 关键点：
 * - **先算候选再取整**：不能简单按比例缩放后四舍五入，那样经常得到超过上限的尺寸
 *   （例如 4000x3000 直接按 800 万算得 3456x2592 = 8,957,952 > 8,000,000）。
 *   这里对每个候选宽（[ResizePolicy.align] 的整数倍）反推满足像素上限的最大高，
 *   再对整组候选统一校验 [SizeSpec.pixels] 与等比误差，最后挑像素最大的。
 * - **等比误差分两档**：优先在误差 ≤ 0.1% 的候选里挑像素最大的，其次放宽到
 *   [ResizePolicy.maxAspectTolerance]。若 0.1% 档的候选像素数远小于最优（< 98%），
 *   则采用 0.5% 档，避免为追求精确比例而把图缩得明显更小。
 * - **幂等**：输出尺寸必然满足 `pixels <= limitPixels`，再次规划会命中 KEPT 分支，尺寸不变。
 */
object ResizePlanner {

  /** 第一档（严格）等比误差：0.1%。 */
  private const val PREFERRED_TOLERANCE = 0.001

  /** 第二档候选像素数达到最优的该比例时才优先选第一档，避免为精确比例牺牲过多像素。 */
  private const val PREFERRED_PIXEL_RATIO = 0.98

  private const val EPS = 1e-9

  /**
   * 规划目标尺寸。
   *
   * 规则（与接口契约 §1 一致）：
   * 1. `pixels <= limitPixels && !alwaysAlign` → [ResizeOutcome.KEPT]，target 等于 source；
   * 2. 宽高比不在 `[minAspect, maxAspect]`（双向判定）→ [ResizeOutcome.REJECTED_ASPECT]；
   * 3. 其余 → [ResizeOutcome.RESIZED]，target 两边都是 [ResizePolicy.align] 的倍数、
   *    `pixels <= limitPixels`、等比误差 ≤ [ResizePolicy.maxAspectTolerance]。
   *
   * 唯一的行为补充：[ResizePolicy.alwaysAlign] 为 true、原图未超像素上限、但小图上任何对齐尺寸
   * 都会让等比误差超容差时（对齐一格就 > 0.5%），返回 KEPT（不为了对齐把图压变形）。
   */
  fun plan(source: SizeSpec, policy: ResizePolicy = ResizePolicy()): ResizeDecision {
    val limit = policy.limitPixels
    if (!source.isValid || limit <= 0L) {
      return ResizeDecision(
        source = source,
        target = source,
        outcome = ResizeOutcome.REJECTED_ASPECT,
        reason = "图片尺寸非法：$source",
      )
    }

    val aspect = source.aspect
    if (aspect < policy.minAspect || aspect > policy.maxAspect) {
      return ResizeDecision(
        source = source,
        target = source,
        outcome = ResizeOutcome.REJECTED_ASPECT,
        reason = "宽高比 ${formatAspect(aspect)} 超出允许范围 " +
          "[${formatAspect(policy.minAspect)}, ${formatAspect(policy.maxAspect)}]",
      )
    }

    val align = maxOf(1, policy.align)

    if (source.pixels <= limit && !policy.alwaysAlign) {
      return ResizeDecision(
        source = source,
        target = source,
        outcome = ResizeOutcome.KEPT,
        reason = "总像素 ${formatPixels(source.pixels)} 未超过上限 ${formatPixels(limit)}，保持原尺寸",
      )
    }

    if (source.pixels <= limit && source.isAlignedTo(align)) {
      return ResizeDecision(
        source = source,
        target = source,
        outcome = ResizeOutcome.RESIZED,
        reason = "已满足 $align 对齐且总像素未超上限，尺寸不变",
      )
    }

    val hardTolerance = minOf(maxOf(policy.maxAspectTolerance, 0.0), 1.0)
    val strictTolerance = minOf(PREFERRED_TOLERANCE, hardTolerance)

    val strict = search(source, limit, align, strictTolerance)
    val loose = search(source, limit, align, hardTolerance)

    if (strict == null && loose == null && source.pixels <= limit) {
      // 只有 alwaysAlign 会走到这里：小图上「对齐一格」造成的比例变化就可能超过容差
      // （例：1007x1001，对齐到 16 任一侧都会差 0.6%）。原图本来就没超像素上限，
      // 保持原尺寸比强行对齐导致变形更合理，这里按 KEPT 返回。
      return ResizeDecision(
        source = source,
        target = source,
        outcome = ResizeOutcome.KEPT,
        reason = "原图未超像素上限，且对齐后等比误差会超过 " +
          "${formatPercent(hardTolerance)}，保持原尺寸",
      )
    }

    val target = when {
      strict == null -> loose ?: fallback(source, limit, align)
      loose == null -> strict
      strict.pixels >= (loose.pixels * PREFERRED_PIXEL_RATIO).toLong() -> strict
      else -> loose
    }

    val error = abs(target.aspect - aspect) / aspect
    return ResizeDecision(
      source = source,
      target = target,
      outcome = ResizeOutcome.RESIZED,
      reason = "总像素 ${formatPixels(source.pixels)} 超过上限 ${formatPixels(limit)}，" +
        "缩放为 $target（占上限 ${formatPercent(target.pixels.toDouble() / limit)}，" +
        "等比误差 ${formatPercent(error)}）",
    )
  }

  /**
   * 把长边缩放到 [longSide]（另一边等比），两边按 [align] 对齐。
   *
   * [align] 为 1（默认）时长边**精确**等于 [longSide]；长边已不大于 [longSide] 时原样返回，
   * 不做放大小图。
   */
  fun planForLongSide(source: SizeSpec, longSide: Int, align: Int = 1): SizeSpec {
    if (!source.isValid || longSide <= 0) return source
    if (source.longSide <= longSide) return source

    val a = maxOf(1, align)
    val targetLong = maxOf(a, (longSide / a) * a)
    val scale = targetLong.toDouble() / source.longSide.toDouble()

    return if (source.width >= source.height) {
      SizeSpec(targetLong, alignRound(source.height.toDouble() * scale, a))
    } else {
      SizeSpec(alignRound(source.width.toDouble() * scale, a), targetLong)
    }
  }

  /**
   * 在给定等比误差 [tolerance] 内搜索像素最大的合法候选。
   *
   * 对每个候选宽 w（align 的倍数），取「像素上限允许的最大高」与「最接近等比的高」两个候选，
   * 逐个校验 `err <= tolerance && pixels <= limit`，保留像素最大者。
   */
  private fun search(
    source: SizeSpec,
    limit: Long,
    align: Int,
    tolerance: Double,
  ): SizeSpec? {
    val heightPerWidth = source.height.toDouble() / source.width.toDouble()
    // w * (w / aspect) <= limit  →  w <= sqrt(limit * aspect)，放宽 1% 以免边界漏选
    val maxWidth = (sqrt(limit.toDouble() * source.aspect * 1.01) + align).toInt()
    val startWidth = alignDown(minOf(source.width, maxWidth), align)

    var best: SizeSpec? = null
    var bestPixels = -1L
    var w = startWidth
    while (w >= align) {
      val idealHeight = w * heightPerWidth
      val heightByPixels = clampedHeight(limit / w)
      val heightByAspect = clampedHeight((idealHeight * (1.0 + tolerance)).toLong())
      val maxHeight = alignDown(minOf(heightByPixels, heightByAspect, source.height), align)
      if (maxHeight >= align) {
        val nearHeight = alignRound(idealHeight, align).coerceIn(align, maxHeight)
        // 两个候选：像素最大的高、最贴近等比的高
        val first = maxHeight
        val second = nearHeight
        val pixels = tryAccept(source, w, first, limit, tolerance, bestPixels)
        if (pixels != null) {
          bestPixels = pixels
          best = SizeSpec(w, first)
        }
        if (second != first) {
          val secondPixels = tryAccept(source, w, second, limit, tolerance, bestPixels)
          if (secondPixels != null) {
            bestPixels = secondPixels
            best = SizeSpec(w, second)
          }
        }
      }
      w -= align
    }
    return best
  }

  /** 校验单个候选，命中则返回像素数，否则返回 null。 */
  private fun tryAccept(
    source: SizeSpec,
    width: Int,
    height: Int,
    limit: Long,
    tolerance: Double,
    currentBestPixels: Long,
  ): Long? {
    if (width <= 0 || height <= 0) return null
    val pixels = width.toLong() * height.toLong()
    if (pixels > limit) return null
    val error = abs(width.toDouble() / height - source.aspect) / source.aspect
    if (error > tolerance + EPS) return null
    return if (pixels > currentBestPixels) pixels else null
  }

  /** 极端参数下（上限小于一个对齐格）的兜底：保证两边对齐，尽量不超上限。 */
  private fun fallback(source: SizeSpec, limit: Long, align: Int): SizeSpec {
    val widthCap = (sqrt(limit.toDouble() * source.aspect * 1.01) + align).toInt()
    var w = alignDown(minOf(source.width, widthCap), align).coerceAtLeast(align)
    var h = alignDown(minOf(source.height, clampedHeight(limit / w)), align).coerceAtLeast(align)
    while (w > align && w.toLong() * h > limit) w -= align
    while (h > align && w.toLong() * h > limit) h -= align
    return SizeSpec(w, h)
  }

  private fun clampedHeight(value: Long): Int = value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

  private fun alignDown(value: Int, align: Int): Int = (value / align) * align

  private fun alignRound(value: Double, align: Int): Int {
    val rounded = (value / align).roundToInt() * align
    return if (rounded <= 0) align else rounded
  }

  private fun alignRound(value: Int, align: Int): Int {
    val rounded = (value.toDouble() / align).roundToInt() * align
    return if (rounded <= 0) align else rounded
  }

  private fun formatAspect(aspect: Double): String = when {
    aspect.isNaN() || aspect.isInfinite() -> aspect.toString()
    aspect >= 1.0 -> String.format(Locale.US, "%.2f:1", aspect)
    else -> String.format(Locale.US, "1:%.2f", 1.0 / aspect)
  }

  private fun formatPixels(pixels: Long): String = String.format(Locale.US, "%,d", pixels)

  private fun formatPercent(ratio: Double): String = String.format(Locale.US, "%.2f%%", ratio * 100.0)
}
