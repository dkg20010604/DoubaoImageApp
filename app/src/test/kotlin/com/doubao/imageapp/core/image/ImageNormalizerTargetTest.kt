package com.doubao.imageapp.core.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ImageNormalizer.normalizeTo` 的「目标尺寸不再被夹取」与合成 decision 的单测。
 *
 * 说明：真正的解码/编码依赖 Android `Bitmap`，JVM 单测跑不了；这里覆盖的是 normalizeTo 中
 * 与 Android 无关的全部逻辑 —— **喂给解码器的目标尺寸**（[sanitizeTarget]）和
 * **回报的 decision**（[decisionForTarget]）。二者若被 8MP 规则改写，测试立刻失败。
 */
class ImageNormalizerTargetTest {

  @Test
  fun requestedTargetIsNotClampedByPolicy() {
    val source = SizeSpec(4000, 3000)

    // 调用方用法：按模型档位先算目标（Qwen 长边 2048，16 对齐）
    val planned = ResizePlanner.planForLongSide(source, 2048, 16)
    assertEquals(SizeSpec(2048, 1536), planned)

    // 8MP + 16 对齐规则给出的是完全不同的一套尺寸，用它证明目标没被改写
    val byPolicy = ResizePlanner.plan(source).target
    assertEquals(SizeSpec(3264, 2448), byPolicy)
    assertNotEquals(byPolicy, planned)

    val requested = SizeSpec(2048, 1360)
    assertEquals("喂给解码器的必须是调用方给的原值", requested, sanitizeTarget(requested))
    assertNotEquals("不能被 8MP 规则改写", byPolicy, sanitizeTarget(requested))

    val decision = decisionForTarget(source, sanitizeTarget(requested))
    assertEquals(source, decision.source)
    assertEquals(requested, decision.target)
    assertEquals(2_785_280L, decision.target.pixels)
    assertEquals(ResizeOutcome.RESIZED, decision.outcome)
    assertEquals("按指定目标尺寸解码", decision.reason)
  }

  @Test
  fun targetEqualsSourceIsKept() {
    val source = SizeSpec(1200, 900)
    val decision = decisionForTarget(source, sanitizeTarget(source))
    assertEquals(ResizeOutcome.KEPT, decision.outcome)
    assertEquals(source, decision.target)
    assertEquals("按指定目标尺寸解码", decision.reason)
  }

  @Test
  fun overLimitTargetIsStillNotClamped() {
    // 故意传一个超过 8MP 的目标：normalizeTo 不做像素上限校验（那是 ResizePlanner / ArkInputValidator 的职责）
    val requested = SizeSpec(4096, 3072)
    assertTrue("前提：目标超过 8MP", requested.pixels > ResizePolicy().limitPixels)
    assertEquals(requested, sanitizeTarget(requested))
    assertEquals(requested, decisionForTarget(SizeSpec(6000, 4000), requested).target)
  }

  @Test
  fun invalidTargetIsRejected() {
    assertThrows(IllegalArgumentException::class.java) { sanitizeTarget(SizeSpec(0, 100)) }
    assertThrows(IllegalArgumentException::class.java) { sanitizeTarget(SizeSpec(100, -1)) }
    assertThrows(IllegalArgumentException::class.java) { sanitizeTarget(SizeSpec(0, 0)) }
  }
}
