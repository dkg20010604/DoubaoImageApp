package com.doubao.imageapp.core.image

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 缩放规划器的单测：参考值、边界、极端比例、幂等，以及 500 组随机尺寸的不变量。 */
class ResizePlannerTest {

  private val policy = ResizePolicy()

  private fun assertInvariants(
    source: SizeSpec,
    decision: ResizeDecision,
    policy: ResizePolicy = this.policy,
  ) {
    assertEquals("source 不应被改写", source, decision.source)
    val target = decision.target
    when (decision.outcome) {
      ResizeOutcome.KEPT, ResizeOutcome.REJECTED_ASPECT -> {
        assertEquals("KEPT/REJECTED 时 target 必须等于 source", source, target)
      }

      ResizeOutcome.RESIZED -> {
        val align = maxOf(1, policy.align)
        assertEquals("宽必须是 $align 的倍数：$target", 0, target.width % align)
        assertEquals("高必须是 $align 的倍数：$target", 0, target.height % align)
        assertTrue(
          "像素 ${target.pixels} 超过上限 ${policy.limitPixels}",
          target.pixels <= policy.limitPixels,
        )
        val error = abs(target.aspect - source.aspect) / source.aspect
        assertTrue(
          "等比误差 $error 超过 ${policy.maxAspectTolerance}",
          error <= policy.maxAspectTolerance + 1e-9,
        )
        assertTrue("不应放大：$target > $source", target.width <= source.width)
        assertTrue("不应放大：$target > $source", target.height <= source.height)
      }
    }
  }

  @Test
  fun referenceValues() {
    assertEquals(SizeSpec(3264, 2448), ResizePlanner.plan(SizeSpec(4000, 3000)).target)
    assertEquals(SizeSpec(3456, 2304), ResizePlanner.plan(SizeSpec(6000, 4000)).target)
    assertEquals(SizeSpec(3264, 2448), ResizePlanner.plan(SizeSpec(4032, 3024)).target)
    assertEquals(SizeSpec(2816, 2816), ResizePlanner.plan(SizeSpec(9000, 9000)).target)
  }

  @Test
  fun referenceValuesAreResizedAndKeepAlmostAllPixels() {
    val sources = listOf(
      SizeSpec(4000, 3000),
      SizeSpec(6000, 4000),
      SizeSpec(4032, 3024),
      SizeSpec(9000, 9000),
    )
    for (source in sources) {
      val decision = ResizePlanner.plan(source)
      assertEquals("$source 应触发缩放", ResizeOutcome.RESIZED, decision.outcome)
      assertInvariants(source, decision)
      val used = decision.target.pixels.toDouble() / policy.limitPixels
      assertTrue("$source 像素利用率只有 ${used * 100}%", used >= 0.98)
      assertNotEquals(source, decision.target)
    }
  }

  /** 恰好 8,000,000 像素：命中 `pixels <= limit` 分支，必须是 KEPT 而不是 RESIZED。 */
  @Test
  fun exactlyAtLimitIsKept() {
    val source = SizeSpec(8000, 1000)
    assertEquals(8_000_000L, source.pixels)
    val decision = ResizePlanner.plan(source)
    assertEquals(ResizeOutcome.KEPT, decision.outcome)
    assertEquals(source, decision.target)
    assertInvariants(source, decision)
  }

  @Test
  fun justOverLimitIsResized() {
    val source = SizeSpec(8000, 1001)
    assertTrue(source.pixels > policy.limitPixels)
    val decision = ResizePlanner.plan(source)
    assertEquals(ResizeOutcome.RESIZED, decision.outcome)
    assertInvariants(source, decision)
    assertTrue(decision.target.pixels <= policy.limitPixels)
  }

  @Test
  fun smallImagesAreKept() {
    for (source in listOf(SizeSpec(1000, 1000), SizeSpec(64, 64), SizeSpec(16, 16))) {
      val decision = ResizePlanner.plan(source)
      assertEquals("$source 应保持原尺寸", ResizeOutcome.KEPT, decision.outcome)
      assertEquals(source, decision.target)
      assertInvariants(source, decision)
    }
  }

  @Test
  fun aspectOutOfRangeIsRejectedBothWays() {
    val tooWide = SizeSpec(20000, 800)
    assertEquals(25.0, tooWide.aspect, 1e-9)
    val wideDecision = ResizePlanner.plan(tooWide)
    assertEquals(ResizeOutcome.REJECTED_ASPECT, wideDecision.outcome)
    assertEquals(tooWide, wideDecision.target)
    assertTrue(wideDecision.reason.isNotBlank())
    assertInvariants(tooWide, wideDecision)

    val tooTall = SizeSpec(800, 20000)
    assertEquals(0.04, tooTall.aspect, 1e-9)
    val tallDecision = ResizePlanner.plan(tooTall)
    assertEquals(ResizeOutcome.REJECTED_ASPECT, tallDecision.outcome)
    assertEquals(tooTall, tallDecision.target)
    assertInvariants(tooTall, tallDecision)
  }

  /** 恰好 16:1 / 1:16 仍在区间内（边界是闭区间）。 */
  @Test
  fun aspectExactlyAtBoundaryIsAccepted() {
    val landscape = SizeSpec(16000, 1000)
    assertEquals(16.0, landscape.aspect, 1e-9)
    val portrait = SizeSpec(1000, 16000)
    assertEquals(1.0 / 16.0, portrait.aspect, 1e-9)
    for (source in listOf(landscape, portrait)) {
      val decision = ResizePlanner.plan(source)
      assertEquals("$source 的宽高比在边界上，应可缩放", ResizeOutcome.RESIZED, decision.outcome)
      assertInvariants(source, decision)
    }
  }

  /** 1:8 竖图：正确识别长边、保持比例、像素不超上限。 */
  @Test
  fun portraitOneToEightIsResizedCorrectly() {
    val source = SizeSpec(2000, 16000)
    assertEquals(32_000_000L, source.pixels)
    assertEquals(1.0 / 8.0, source.aspect, 1e-9)
    val decision = ResizePlanner.plan(source)
    assertEquals(ResizeOutcome.RESIZED, decision.outcome)
    assertInvariants(source, decision)
    assertTrue("竖图不应被转成横图：${decision.target}", decision.target.height > decision.target.width)
    assertEquals(1.0 / 8.0, decision.target.aspect, 0.01)
  }

  /** 原始尺寸不是 16 的倍数时，取整不能把像素顶出上限。 */
  @Test
  fun nonDivisibleSourceStillAligns() {
    val source = SizeSpec(4001, 3001)
    val decision = ResizePlanner.plan(source)
    assertEquals(ResizeOutcome.RESIZED, decision.outcome)
    assertInvariants(source, decision)
    assertEquals(0, decision.target.width % 16)
    assertEquals(0, decision.target.height % 16)
    assertTrue(
      "像素利用率过低：${decision.target}",
      decision.target.pixels.toDouble() / policy.limitPixels >= 0.95,
    )
  }

  /** 4000x3000 这类「先缩放再取整」会超限的经典输入，必须做候选校验。 */
  @Test
  fun roundingUpWouldExceedLimit() {
    val naive = SizeSpec(3456, 2592)
    assertTrue("前提：朴素取整会超限", naive.pixels > policy.limitPixels)
    val decision = ResizePlanner.plan(SizeSpec(4000, 3000))
    assertTrue(decision.target.pixels <= policy.limitPixels)
    assertNotEquals(naive, decision.target)
  }

  @Test
  fun planForLongSideKeepsExactLongSide() {
    assertEquals(SizeSpec(1280, 960), ResizePlanner.planForLongSide(SizeSpec(4032, 3024), 1280))
    assertEquals(1280, ResizePlanner.planForLongSide(SizeSpec(4032, 3024), 1280).longSide)
    assertEquals(SizeSpec(1280, 960), ResizePlanner.planForLongSide(SizeSpec(4000, 3000), 1280))
    // 竖图：长边是高度
    val portrait = ResizePlanner.planForLongSide(SizeSpec(3024, 4032), 1280)
    assertEquals(1280, portrait.longSide)
    assertEquals(960, portrait.width)
    // 小图不放大
    val small = SizeSpec(800, 600)
    assertEquals(small, ResizePlanner.planForLongSide(small, 1280))
    // 对齐大于 1 时两边都是对齐倍数
    val aligned = ResizePlanner.planForLongSide(SizeSpec(4000, 3000), 1281, align = 16)
    assertEquals(0, aligned.width % 16)
    assertEquals(0, aligned.height % 16)
    assertEquals(1280, aligned.longSide)
  }

  @Test
  fun repeatedCallsAreIdempotent() {
    val sources = listOf(
      SizeSpec(4000, 3000),
      SizeSpec(8000, 1000),
      SizeSpec(9000, 9000),
      SizeSpec(12000, 4000),
      SizeSpec(2000, 16000),
      SizeSpec(4001, 3001),
      SizeSpec(1920, 1080),
    )
    for (source in sources) {
      val first = ResizePlanner.plan(source)
      val second = ResizePlanner.plan(source)
      assertEquals("同一输入两次结果必须相同：$source", first, second)
      val again = ResizePlanner.plan(first.target)
      assertEquals("plan(plan(x).target) 必须等于 plan(x).target：$source", first.target, again.target)
      assertEquals("输出再规划应命中 KEPT", ResizeOutcome.KEPT, again.outcome)
      assertInvariants(source, first)
    }
  }

  @Test
  fun alwaysAlignNeverUpscales() {
    // 4001x3001 超限：强制对齐后仍是 RESIZED，且不放大、不超限
    val big = SizeSpec(4001, 3001)
    val decision = ResizePlanner.plan(big, policy.copy(alwaysAlign = true))
    assertEquals(ResizeOutcome.RESIZED, decision.outcome)
    assertInvariants(big, decision, policy.copy(alwaysAlign = true))
    assertTrue(decision.target.width <= big.width)
    assertTrue(decision.target.height <= big.height)

    // 已对齐且未超限：强制对齐情况下尺寸不变
    val aligned = SizeSpec(1008, 1008)
    val kept = ResizePlanner.plan(aligned, policy.copy(alwaysAlign = true))
    assertEquals(aligned, kept.target)

    // 小图（未超限）如果对齐必然破坏等比（对齐一格就有 0.6% 误差），保持原尺寸而不是变形
    val tiny = SizeSpec(1007, 1001)
    val tinyDecision = ResizePlanner.plan(tiny, policy.copy(alwaysAlign = true))
    assertEquals(ResizeOutcome.KEPT, tinyDecision.outcome)
    assertEquals(tiny, tinyDecision.target)
  }

  @Test
  fun customAlignAndLimitAreHonoured() {
    val custom = ResizePolicy(limitPixels = 1_000_000, align = 32)
    val source = SizeSpec(4000, 3000)
    val decision = ResizePlanner.plan(source, custom)
    assertEquals(ResizeOutcome.RESIZED, decision.outcome)
    assertInvariants(source, decision, custom)
    assertEquals(0, decision.target.width % 32)
    assertEquals(0, decision.target.height % 32)
    assertTrue(decision.target.pixels <= custom.limitPixels)
  }

  /** 500 组随机尺寸的不变量：像素 ≤ 8e6、两边 %16 == 0、等比误差 ≤ 0.5%、幂等。 */
  @Test
  fun randomSizesKeepInvariants() {
    val random = Random(20260101L)
    var kept = 0
    var resized = 0
    repeat(500) {
      val aspect = exp(-2.75 + random.nextDouble() * 5.5) // ≈[0.064, 15.6]
      val longSide = random.nextInt(200, 20001)
      val source = if (random.nextBoolean()) {
        SizeSpec(longSide, (longSide / aspect).roundToInt().coerceAtLeast(1))
      } else {
        SizeSpec((longSide * aspect).roundToInt().coerceAtLeast(1), longSide)
      }

      assertTrue(
        "生成样本的宽高比越界：$source",
        source.aspect >= policy.minAspect && source.aspect <= policy.maxAspect,
      )

      val decision = ResizePlanner.plan(source)
      when (decision.outcome) {
        ResizeOutcome.KEPT -> {
          kept++
          assertTrue("$source 未超限却缩放了", source.pixels <= policy.limitPixels)
          assertEquals(source, decision.target)
        }

        ResizeOutcome.RESIZED -> {
          resized++
          assertTrue("$source 未超限却被缩放", source.pixels > policy.limitPixels)
        }

        ResizeOutcome.REJECTED_ASPECT -> throw AssertionError("$source 不应被拒绝")
      }

      assertInvariants(source, decision)

      val again = ResizePlanner.plan(decision.target)
      assertEquals("幂等失败：$source", decision.target, again.target)
      assertEquals("输出再规划必须是 KEPT：$source", ResizeOutcome.KEPT, again.outcome)
    }

    assertTrue("随机样本里 KEPT 太少：$kept", kept >= 20)
    assertTrue("随机样本里 RESIZED 太少：$resized", resized >= 100)
  }
}
