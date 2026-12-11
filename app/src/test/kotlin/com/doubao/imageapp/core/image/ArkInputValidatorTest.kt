package com.doubao.imageapp.core.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ark 输入校验的单测：体积 / 短边 / 宽高比 / 总像素 / 格式，以及边界值。 */
class ArkInputValidatorTest {

  private fun problems(
    size: SizeSpec,
    bytes: Long = 500_000,
    mime: String = "image/jpeg",
    limits: ArkInputLimits = ArkInputLimits(),
  ): List<String> = ArkInputValidator.problems(size, bytes, mime, limits)

  @Test
  fun normalJpegPasses() {
    assertEquals(emptyList<String>(), problems(SizeSpec(1024, 1024)))
    assertTrue(ArkInputValidator.isValid(SizeSpec(1024, 1024), 500_000, "image/jpeg"))
    assertTrue(ArkInputValidator.isValid(SizeSpec(4000, 3000), 3_000_000, "image/png"))
  }

  @Test
  fun unsupportedMimeIsReported() {
    val result = problems(SizeSpec(1024, 1024), mime = "image/webp")
    assertEquals(1, result.size)
    assertTrue(result[0].contains("不支持的图片格式"))
    assertTrue(result[0].contains("image/webp"))
    assertFalse(ArkInputValidator.isValid(SizeSpec(1024, 1024), 500_000, "image/gif"))
  }

  @Test
  fun mimeComparisonIgnoresCaseAndSpaces() {
    assertTrue(ArkInputValidator.isValid(SizeSpec(1024, 1024), 500_000, "IMAGE/JPEG"))
    assertTrue(ArkInputValidator.isValid(SizeSpec(1024, 1024), 500_000, " image/png "))
    assertFalse(ArkInputValidator.isValid(SizeSpec(1024, 1024), 500_000, ""))
  }

  @Test
  fun oversizedBytesAreReported() {
    val limits = ArkInputLimits(maxBytes = 10L * 1024 * 1024)
    val result = problems(SizeSpec(1024, 1024), bytes = 10L * 1024 * 1024 + 1, limits = limits)
    assertEquals(1, result.size)
    assertTrue(result[0].contains("文件体积"))
    assertTrue(result[0].contains("超过上限"))
  }

  @Test
  fun exactlyMaxBytesIsAllowed() {
    val limits = ArkInputLimits(maxBytes = 10L * 1024 * 1024)
    assertEquals(
      emptyList<String>(),
      problems(SizeSpec(1024, 1024), bytes = 10L * 1024 * 1024, limits = limits),
    )
  }

  @Test
  fun emptyBytesAreReported() {
    val result = problems(SizeSpec(1024, 1024), bytes = 0)
    assertEquals(1, result.size)
    assertTrue(result[0].contains("为空"))
  }

  @Test
  fun shortSideBelowMinimumIsReported() {
    // 100x13：宽高比 7.69 合法，只应有「短边」一条问题
    val result = problems(SizeSpec(100, 13))
    assertEquals(1, result.size)
    assertTrue(result[0].contains("短边"))
    assertTrue(result[0].contains("14"))
    // 恰好 14 通过
    assertEquals(emptyList<String>(), problems(SizeSpec(100, 14)))
  }

  @Test
  fun tooWideAspectIsReported() {
    val result = problems(SizeSpec(20000, 800))
    assertEquals(1, result.size)
    assertTrue(result[0].contains("宽高比"))
    assertTrue(result[0].contains("16.00:1") || result[0].contains("25.00:1"))
  }

  @Test
  fun tooTallAspectIsReported() {
    val result = problems(SizeSpec(800, 20000))
    assertEquals(1, result.size)
    assertTrue(result[0].contains("宽高比"))
  }

  @Test
  fun aspectExactlyAtBoundaryIsAllowed() {
    assertEquals(emptyList<String>(), problems(SizeSpec(16000, 1000)))
    assertEquals(emptyList<String>(), problems(SizeSpec(1000, 16000)))
  }

  @Test
  fun tooManyPixelsIsReported() {
    val result = problems(SizeSpec(9000, 9000))
    assertEquals(1, result.size)
    assertTrue(result[0].contains("总像素"))
    assertTrue(result[0].contains("超过上限"))
  }

  @Test
  fun exactlyMaxPixelsIsAllowed() {
    // 6000x6000 = 36,000,000，恰好等于默认上限
    assertEquals(36_000_000L, SizeSpec(6000, 6000).pixels)
    assertEquals(emptyList<String>(), problems(SizeSpec(6000, 6000)))
  }

  @Test
  fun multipleProblemsAreAllReported() {
    // 格式（image/gif）+ 体积（20MB）+ 宽高比（25:1）→ 三条
    val limits = ArkInputLimits()
    val result = problems(SizeSpec(20000, 800), bytes = 20L * 1024 * 1024, mime = "image/gif", limits = limits)
    assertEquals(3, result.size)
    assertTrue(result[0].contains("不支持的图片格式"))
    assertTrue(result[1].contains("文件体积"))
    assertTrue(result[2].contains("宽高比"))
  }

  @Test
  fun invalidSizeIsReported() {
    val result = problems(SizeSpec(0, 0))
    assertEquals(1, result.size)
    assertTrue(result[0].contains("尺寸非法"))
    assertFalse(ArkInputValidator.isValid(SizeSpec(-1, 100), 1000, "image/jpeg"))
  }

  @Test
  fun customLimitsAreRespected() {
    val limits = ArkInputLimits(
      maxBytes = 1000,
      minSidePx = 100,
      minAspect = 0.5,
      maxAspect = 2.0,
      maxTotalPixels = 500_000,
      allowedMime = setOf("image/png"),
    )
    assertEquals(emptyList<String>(), problems(SizeSpec(500, 500), bytes = 900, mime = "image/png", limits = limits))
    // 3000x1000：宽高比 3（>2）、像素 300 万（>50 万），配上超长体积与不支持的格式 → 四条
    val result = problems(SizeSpec(3000, 1000), bytes = 2000, mime = "image/jpeg", limits = limits)
    assertTrue(result.isNotEmpty())
    assertTrue(result.any { it.contains("不支持的图片格式") })
    assertTrue(result.any { it.contains("文件体积") })
    assertTrue(result.any { it.contains("宽高比") })
    assertTrue(result.any { it.contains("总像素") })
  }

  @Test
  fun isValidMatchesProblems() {
    val cases = listOf(
      Triple(SizeSpec(1024, 1024), 500_000L, "image/jpeg"),
      Triple(SizeSpec(20000, 800), 500_000L, "image/jpeg"),
      Triple(SizeSpec(1024, 1024), 20_000_000L, "image/png"),
      Triple(SizeSpec(9000, 9000), 500_000L, "image/png"),
      Triple(SizeSpec(1024, 1024), 500_000L, "image/webp"),
    )
    for ((size, bytes, mime) in cases) {
      assertEquals(
        "isValid 与 problems 不一致：$size $bytes $mime",
        problems(size, bytes, mime).isEmpty(),
        ArkInputValidator.isValid(size, bytes, mime),
      )
    }
  }
}
