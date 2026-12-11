package com.doubao.imageapp.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 输入图格式识别 + 透明背景门控（5.0 Pro/Flash HTTP 400 的根因修复） */
class TransparentGateTest {

  private val pngHeader = byteArrayOf(
    0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
    0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
  )

  @Test
  fun `PNG 魔数识别为 PNG`() {
    assertEquals(InputImageFormat.PNG, InputImageFormat.of(pngHeader))
    assertTrue(InputImageFormat.isPng(pngHeader))
    assertEquals("image/png", InputImageFormat.of(pngHeader).mime)
  }

  @Test
  fun `JPEG 头与截断头都不是 PNG`() {
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0)
    assertEquals(InputImageFormat.OTHER, InputImageFormat.of(jpeg))
    assertFalse(InputImageFormat.isPng(jpeg.copyOf(4)))
    assertFalse(InputImageFormat.isPng(ByteArray(0)))
    // 后缀改成 .png 但内容仍是 JPEG，也必须判为 OTHER
    assertFalse(InputImageFormat.isPng(jpeg))
    assertEquals("image/jpeg", InputImageFormat.of(jpeg).mime)
  }

  @Test
  fun `非 PNG 输入强制关闭 且只发 JPEG`() {
    val d = TransparentGate.resolve(
      inputIsPng = false,
      modelSupportsTransparent = true,
      userEnabled = true, // 即使强行传 true
    )
    assertFalse("非 PNG 时开关不可操作", d.available)
    assertFalse("非 PNG 时绝不能生效", d.effective)
    assertEquals("image/jpeg", d.referenceMime)
    assertTrue(d.reason.contains("强制关闭"))
  }

  @Test
  fun `模型不支持透明时强制关闭`() {
    val d = TransparentGate.resolve(
      inputIsPng = true,
      modelSupportsTransparent = false,
      userEnabled = true,
    )
    assertFalse(d.available)
    assertFalse(d.effective)
    assertEquals("image/jpeg", d.referenceMime)
  }

  @Test
  fun `PNG 加支持模型且用户打开才生效 并发 PNG 与 transparent`() {
    val on = TransparentGate.resolve(true, true, true)
    assertTrue(on.available)
    assertTrue(on.effective)
    assertEquals("image/png", on.referenceMime)
    assertTrue(on.reason.contains("Alpha"))

    val off = TransparentGate.resolve(true, true, false)
    assertTrue("PNG 输入时开关仍可操作", off.available)
    assertFalse("用户没打开就不生效", off.effective)
    assertEquals("image/jpeg", off.referenceMime)
  }

  @Test
  fun `所有 非生效 分支都不会带出 PNG`() {
    // 覆盖真机上触发 400 的组合：非 PNG 输入 + 旧设置残留 true
    val combos = listOf(
      TransparentGate.resolve(false, false, false),
      TransparentGate.resolve(false, false, true),
      TransparentGate.resolve(false, true, false),
      TransparentGate.resolve(false, true, true),
      TransparentGate.resolve(true, false, false),
      TransparentGate.resolve(true, false, true),
      TransparentGate.resolve(true, true, false),
    )
    combos.forEach { d ->
      assertFalse(d.effective)
      assertEquals("image/jpeg", d.referenceMime)
    }
  }
}
