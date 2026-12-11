package com.doubao.imageapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

  private val qwenTurbo = ModelCatalog.imageModel("qwen-image-2.1-turbo")!!
  private val qwenPro = ModelCatalog.imageModel("qwen-image-2.1-pro")!!
  private val qwen30 = ModelCatalog.imageModel("qwen-image-3.0")!!
  private val qwen30Pro = ModelCatalog.imageModel("qwen-image-3.0-pro")!!
  private val seedream40 = ModelCatalog.imageModel("doubao-seedream-4-0-260415")!!

  @Test
  fun `可选模型列表与默认值`() {
    assertEquals(
      listOf(
        "qwen-image-3.0-pro",
        "qwen-image-3.0",
        "qwen-image-2.1-turbo",
        "qwen-image-2.1-pro",
        "doubao-seedream-4-0-260415",
        "doubao-seedream-5-0-pro-260628",
        "doubao-seedream-5-0-flash-260915",
        "doubao-seedream-5-5-261028",
      ),
      ModelCatalog.imageModels.map { it.id },
    )
    assertEquals("qwen-image-2.1-turbo", ModelCatalog.defaultImageModelId)
    assertEquals(ImageProvider.QWEN, ModelCatalog.imageModel(ModelCatalog.defaultImageModelId)!!.provider)
    assertEquals(4, ModelCatalog.imageModelsOf(ImageProvider.QWEN).size)
    assertEquals(4, ModelCatalog.imageModelsOf(ImageProvider.ARK).size)
    assertNull(
      "Seedream 4.5 已于 2026-11-24 下线，不应再出现在可选列表",
      ModelCatalog.imageModels.firstOrNull { it.id == "doubao-seedream-4-5-251128" },
    )
    assertNotNull(ModelCatalog.imageModel("doubao-seedream-5-5-261028"))
    assertTrue(ModelCatalog.imageModel("doubao-seedream-5-5-261028")!!.supportsImageInput)
    assertNull(ModelCatalog.imageModel("qwen-image-1.5"))
    assertNull(ModelCatalog.imageModel("not-a-model"))
    assertNull("官方已无 qwen-image-2.0", ModelCatalog.imageModels.firstOrNull { it.id == "qwen-image-2.0" })
  }

  @Test
  fun `历史模型ID被归一到当前ID`() {
    assertEquals("doubao-seedream-4-0-260415", ModelCatalog.imageModel("doubao-seedream-4-0-250828")!!.id)
    assertEquals("qwen-image-2.1-turbo", ModelCatalog.imageModel("qwen-image-2.0")!!.id)
    assertEquals("qwen-image-2.1-pro", ModelCatalog.imageModel("qwen-image-2.0-pro")!!.id)
    assertEquals("doubao-seedream-4-0-260415", ModelCatalog.canonicalImageModelId("doubao-seedream-4-0-250828"))
    // 已下线的 4.5 若留在旧设置里，必须落到仍可用的 4.0，而不是打出一个必然 404 的 ID
    assertEquals("doubao-seedream-4-0-260415", ModelCatalog.canonicalImageModelId("doubao-seedream-4-5-251128"))
    assertEquals("doubao-seedream-4-0-260415", ModelCatalog.imageModel("doubao-seedream-4-5-251128")!!.id)
    assertEquals("SD4.0", ModelCatalog.imageModelShortName("doubao-seedream-4-5-251128"))
    assertEquals("qwen-image-3.0", ModelCatalog.canonicalImageModelId("qwen-image-3.0"))
  }

  @Test
  fun `Qwen 模型表数值与契约一致`() {
    for (spec in listOf(qwenTurbo, qwenPro, qwen30, qwen30Pro)) {
      assertEquals(ImageProvider.QWEN, spec.provider)
      assertEquals(262_144L, spec.minPixels)
      assertEquals(4_194_304L, spec.maxPixels)
      assertEquals(1.0 / 8.0, spec.minAspect, 1e-9)
      assertEquals(8.0, spec.maxAspect, 1e-9)
      assertEquals(10L * 1024 * 1024, spec.maxInputImageBytes)
      assertTrue(spec.supportedSizes.isEmpty())
      assertTrue(spec.supportsImageInput)
      assertEquals("参考图长边压到 2048", 2048, spec.referenceLongSide)
    }

    assertEquals("千问 2.1 Turbo（最便宜·默认）", qwenTurbo.label)
    assertEquals("千问 2.1 Pro（画质更好）", qwenPro.label)

    // 官方：2.1 系列 1-10 张参考图；3.0 系列 1-3 张
    assertEquals(10, qwenTurbo.maxImages)
    assertEquals(10, qwenPro.maxImages)
    assertEquals(3, qwen30.maxImages)
    assertEquals(3, qwen30Pro.maxImages)

    // 官方原文：negative_prompt 仅 qwen-image-3.0 系列支持
    assertTrue("3.0 支持负向词", qwen30.supportsNegativePrompt)
    assertTrue("3.0 Pro 支持负向词", qwen30Pro.supportsNegativePrompt)
    assertTrue("2.1 不支持负向词", !qwenTurbo.supportsNegativePrompt)
    assertTrue("2.1 Pro 不支持负向词", !qwenPro.supportsNegativePrompt)
  }

  @Test
  fun `Ark 模型表数值与契约一致`() {
    assertEquals(ImageProvider.ARK, seedream40.provider)
    assertEquals(921_600L, seedream40.minPixels)
    assertEquals(16_777_216L, seedream40.maxPixels)
    assertTrue(seedream40.supportsImageInput)
    assertEquals(14, seedream40.maxImages)
    assertEquals(10L * 1024 * 1024, seedream40.maxInputImageBytes)
    assertEquals(listOf("1K", "2K", "4K"), seedream40.supportedSizes)
    assertEquals(1.0 / 16.0, seedream40.minAspect, 1e-9)
    assertEquals(16.0, seedream40.maxAspect, 1e-9)
    assertTrue("Ark 没有负向提示词字段", !seedream40.supportsNegativePrompt)
    assertEquals("Ark 不限长边", 0, seedream40.referenceLongSide)
  }

  @Test
  fun `Seedream 5-0 Pro 与 Flash 按官方2K上限接入`() {
    val pro = ModelCatalog.imageModel("doubao-seedream-5-0-pro-260628")!!
    val flash = ModelCatalog.imageModel("doubao-seedream-5-0-flash-260915")!!
    for (spec in listOf(pro, flash)) {
      assertEquals(ImageProvider.ARK, spec.provider)
      assertEquals(921_600L, spec.minPixels)
      // 官方《图片生成 API》：5.0 pro/flash 图片生成场景总像素上限
      // [1280x720(921600), 2048x2048x1.1025(4624220)]
      assertEquals(4_624_220L, spec.maxPixels)
      assertEquals(1.0 / 16.0, spec.minAspect, 1e-9)
      assertEquals(16.0, spec.maxAspect, 1e-9)
      assertEquals(10, spec.maxImages)
      assertEquals(listOf("1K", "1.5K", "2K"), spec.supportedSizes)
      assertTrue(spec.supportsImageInput)
      assertTrue("5.x 支持透明背景输出", spec.supportsTransparent)
      assertTrue("Ark 没有负向提示词字段", !spec.supportsNegativePrompt)
    }
    assertEquals("SD5.0P", ModelCatalog.imageModelShortName(pro.id))
    assertEquals("SD5.0F", ModelCatalog.imageModelShortName(flash.id))
    // 出图仍按档位出满，且必须落在官方总像素区间内
    for (spec in listOf(pro, flash)) {
      for (aspect in listOf(1.0, 4.0 / 3.0, 9.0 / 16.0, 16.0 / 9.0)) {
        val (w, h) = ModelCatalog.outputSizeForMax(spec, aspect)
        val pixels = w.toLong() * h.toLong()
        assertTrue("5.0 出图不得超官方上限：$spec ${w}x$h", pixels <= 4_624_220L)
        assertTrue("5.0 出图应满足下限：$spec ${w}x$h", pixels >= 921_600L)
      }
    }
  }

  @Test
  fun `已下线的5-0 lite归一到5-0 Pro`() {
    assertEquals(
      "doubao-seedream-5-0-pro-260628",
      ModelCatalog.canonicalImageModelId("doubao-seedream-5-0-260128"),
    )
    assertEquals(
      "doubao-seedream-5-0-pro-260628",
      ModelCatalog.canonicalImageModelId("doubao-seedream-5-0-lite-260128"),
    )
    assertNull(
      "5.0-lite 已下线，不应出现在可选列表",
      ModelCatalog.imageModels.firstOrNull {
        it.id == "doubao-seedream-5-0-260128" || it.id.contains("5-0-lite")
      },
    )
  }

  @Test
  fun `聊天模型表与契约一致`() {
    assertEquals(1, ModelCatalog.chatModels.size)
    assertEquals("deepseek-flash", ModelCatalog.defaultChatModelId)

    val flash = ModelCatalog.chatModel("deepseek-flash")!!
    assertEquals("DeepSeek V4.1 Flash（支持读图）", flash.label)
    assertEquals("https://api.deepseek.com", flash.baseUrl)
    assertTrue("默认增强模型必须支持读图", flash.supportsVision)
    assertTrue(flash.supportsJsonMode)
    assertEquals("high", flash.defaultDetail)
    assertEquals(2048, flash.maxImageSide)

    assertNull(ModelCatalog.chatModel("deepseek-v4-pro"))
    assertNull(ModelCatalog.chatModel("deepseek-chat"))
  }

  @Test
  fun `8MP在4点0上保持原尺寸`() {
    val (w, h) = ModelCatalog.clampOutputSize(seedream40, 3200, 2560)
    assertEquals(3200, w)
    assertEquals(2560, h)
    assertEquals(8_192_000L, w.toLong() * h.toLong())
  }

  @Test
  fun `8MP在Qwen上被夹到上限内`() {
    val (w, h) = ModelCatalog.clampOutputSize(qwenTurbo, 3200, 2560)
    val pixels = w.toLong() * h.toLong()
    assertTrue("pixels=$pixels 应 <= ${qwenTurbo.maxPixels}", pixels <= qwenTurbo.maxPixels)
    assertTrue("pixels=$pixels 应 >= ${qwenTurbo.minPixels}", pixels >= qwenTurbo.minPixels)
    assertEquals(0, w % 16)
    assertEquals(0, h % 16)
    assertEquals("比例应保持 1.25", 1.25, w.toDouble() / h.toDouble(), 0.01)
    assertEquals(2288, w)
    assertEquals(1824, h)
  }

  @Test
  fun `极端比例被拉回允许区间`() {
    val wide = ModelCatalog.clampOutputSize(seedream40, 10000, 100)
    val wideAspect = wide.first.toDouble() / wide.second.toDouble()
    assertTrue("超宽比例 $wideAspect 应 <= 16", wideAspect <= 16.0)
    assertTrue("超宽比例 $wideAspect 应 >= 1/16", wideAspect >= 1.0 / 16.0)
    assertTrue(wide.first.toLong() * wide.second.toLong() in 921_600L..16_777_216L)
    assertEquals(4000, wide.first)
    assertEquals(256, wide.second)

    val tall = ModelCatalog.clampOutputSize(seedream40, 100, 10000)
    val tallAspect = tall.first.toDouble() / tall.second.toDouble()
    assertTrue("超高比例 $tallAspect 应 <= 16", tallAspect <= 16.0)
    assertTrue("超高比例 $tallAspect 应 >= 1/16", tallAspect >= 1.0 / 16.0)
    assertEquals(256, tall.first)
    assertEquals(4000, tall.second)

    val qwenWide = ModelCatalog.clampOutputSize(qwenTurbo, 10000, 100)
    val qwenAspect = qwenWide.first.toDouble() / qwenWide.second.toDouble()
    assertTrue("Qwen 超宽比例 $qwenAspect 应 <= 8", qwenAspect <= 8.0)
    assertTrue("Qwen 超宽比例 $qwenAspect 应 >= 1/8", qwenAspect >= 1.0 / 8.0)
    assertTrue(qwenWide.first.toLong() * qwenWide.second.toLong() <= 4_194_304L)
  }

  @Test
  fun `同一8MP请求在各模型上的结果`() {
    assertEquals(3200 to 2560, ModelCatalog.clampOutputSize(seedream40, 3200, 2560))
    assertEquals(2288 to 1824, ModelCatalog.clampOutputSize(qwenTurbo, 3200, 2560))
    assertEquals(2288 to 1824, ModelCatalog.clampOutputSize(qwenPro, 3200, 2560))
    assertEquals(2288 to 1824, ModelCatalog.clampOutputSize(qwen30, 3200, 2560))
  }

  @Test
  fun `所有模型所有输入都满足不变量`() {
    val samples = listOf(
      1 to 1,
      16 to 16,
      100 to 100,
      4032 to 3024,
      2828 to 2828,
      3200 to 2560,
      5000 to 1000,
      1000 to 5000,
      10000 to 100,
      100 to 10000,
      20000 to 20000,
      100000 to 1,
      921_600 to 1,
    )
    for (spec in ModelCatalog.imageModels) {
      for ((width, height) in samples) {
        val (w, h) = ModelCatalog.clampOutputSize(spec, width, height)
        val pixels = w.toLong() * h.toLong()
        val aspect = w.toDouble() / h.toDouble()
        val label = spec.id + " " + width + "x" + height + " -> " + w + "x" + h
        assertEquals("$label 宽应 16 对齐", 0, w % 16)
        assertEquals("$label 高应 16 对齐", 0, h % 16)
        assertTrue("$label 宽应 > 0", w > 0)
        assertTrue("$label 高应 > 0", h > 0)
        assertTrue("$label 像素 $pixels 应 <= ${spec.maxPixels}", pixels <= spec.maxPixels)
        assertTrue("$label 像素 $pixels 应 >= ${spec.minPixels}", pixels >= spec.minPixels)
        assertTrue("$label 比例 $aspect 应 <= ${spec.maxAspect}", aspect <= spec.maxAspect + 1e-9)
        assertTrue("$label 比例 $aspect 应 >= ${spec.minAspect}", aspect >= spec.minAspect - 1e-9)
      }
    }
  }

  @Test
  fun `按档位出图默认出满maxPixels`() {
    val aspects = listOf(1.0, 4.0 / 3.0, 9.0 / 16.0, 1.0 / 8.0, 8.0)
    for (spec in ModelCatalog.imageModels) {
      for (aspect in aspects) {
        val (w, h) = ModelCatalog.outputSizeForMax(spec, aspect)
        val label = "${spec.id} aspect=$aspect -> ${w}x$h"
        val pixels = w.toLong() * h.toLong()
        assertEquals("$label 宽应 16 对齐", 0, w % 16)
        assertEquals("$label 高应 16 对齐", 0, h % 16)
        assertTrue("$label 像素应不超 max ${spec.maxPixels}", pixels <= spec.maxPixels)
        assertTrue("$label 像素应不低于 min ${spec.minPixels}", pixels >= spec.minPixels)
        val allowed = w.toDouble() / h.toDouble()
        assertTrue("$label 比例 $allowed 应 <= ${spec.maxAspect}", allowed <= spec.maxAspect + 1e-9)
        assertTrue("$label 比例 $allowed 应 >= ${spec.minAspect}", allowed >= spec.minAspect - 1e-9)
        assertTrue(
          "$label 应出满 maxPixels 的 97% 以上（实际 ${pixels * 100 / spec.maxPixels}%）",
          pixels * 100 >= spec.maxPixels * 97,
        )
      }
    }
  }

  @Test
  fun `可选单边限制模式不超sqrt_maxPixels`() {
    val aspects = listOf(1.0, 4.0 / 3.0, 9.0 / 16.0, 1.0 / 8.0, 8.0)
    for (spec in ModelCatalog.imageModels) {
      val maxSide = kotlin.math.sqrt(spec.maxPixels.toDouble())
      for (aspect in aspects) {
        val (w, h) = ModelCatalog.outputSizeForMax(spec, aspect, capLongSide = true)
        val label = "${spec.id} aspect=$aspect cap -> ${w}x$h"
        assertEquals("$label 宽应 16 对齐", 0, w % 16)
        assertEquals("$label 高应 16 对齐", 0, h % 16)
        assertTrue("$label 像素应不超 max ${spec.maxPixels}", w.toLong() * h.toLong() <= spec.maxPixels)
        assertTrue("$label 单边宽 $w 应 <= $maxSide", w <= maxSide + 1)
        assertTrue("$label 单边高 $h 应 <= $maxSide", h <= maxSide + 1)
        val allowed = w.toDouble() / h.toDouble()
        assertTrue("$label 比例 $allowed 应 <= ${spec.maxAspect}", allowed <= spec.maxAspect + 1e-9)
        assertTrue("$label 比例 $allowed 应 >= ${spec.minAspect}", allowed >= spec.minAspect - 1e-9)
      }
    }
  }

  @Test
  fun `正方形出图像素等于各模型maxPixels`() {
    assertEquals(2048 to 2048, ModelCatalog.outputSizeForMax(qwen30, 1.0))
    assertEquals(2048 to 2048, ModelCatalog.outputSizeForMax(qwenTurbo, 1.0))
    assertEquals(4096 to 4096, ModelCatalog.outputSizeForMax(seedream40, 1.0))
    assertEquals(2880 to 2880, ModelCatalog.outputSizeForMax(
      ModelCatalog.imageModel("doubao-seedream-5-5-261028")!!, 1.0,
    ))
    // 正方形是两种模式的交界点，单边限制不改变结果
    assertEquals(2880 to 2880, ModelCatalog.outputSizeForMax(
      ModelCatalog.imageModel("doubao-seedream-5-5-261028")!!, 1.0, capLongSide = true,
    ))
  }

  @Test
  fun `竖图默认出满不再随参考图缩水`() {
    // 修复前：9:16 竖图 Qwen 出图 1152x2048 = 2.36MP（跟参考图走）
    // 默认出满：1520x2720 ≈ 4.13MP（受 16 对齐影响，98.6%）
    val (w, h) = ModelCatalog.outputSizeForMax(qwenTurbo, 9.0 / 16.0)
    assertTrue("竖图应出满 4MP 以上：${w}x$h", w.toLong() * h.toLong() >= 4_000_000L)
    assertTrue("仍保持竖图比例", h > w)

    // 开启单边限制时回到长边 2048、短边 1152
    val capped = ModelCatalog.outputSizeForMax(qwenTurbo, 9.0 / 16.0, capLongSide = true)
    assertEquals(2048, maxOf(capped.first, capped.second))
    assertEquals(1152, minOf(capped.first, capped.second))
  }

  @Test
  fun `SD55默认出满时竖图长边3840即上轮400的尺寸`() {
    val sd55 = ModelCatalog.imageModel("doubao-seedream-5-5-261028")!!
    val (w, h) = ModelCatalog.outputSizeForMax(sd55, 9.0 / 16.0)
    assertEquals("默认出满：2160x3840", 2160, minOf(w, h))
    assertEquals("默认出满：2160x3840", 3840, maxOf(w, h))

    val capped = ModelCatalog.outputSizeForMax(sd55, 9.0 / 16.0, capLongSide = true)
    assertEquals("单边限制后长边 <= 2880", 2880, maxOf(capped.first, capped.second))
  }

  @Test
  fun `极端比例被夹进区间且仍出满`() {
    val tooWide = ModelCatalog.outputSizeForMax(qwenTurbo, 100.0)
    assertTrue("超宽应夹到 8:1", tooWide.first.toDouble() / tooWide.second <= 8.0 + 1e-9)
    assertTrue("超宽仍出满", tooWide.first.toLong() * tooWide.second.toLong() >= qwenTurbo.maxPixels * 97 / 100)

    val tooTall = ModelCatalog.outputSizeForMax(qwenTurbo, 0.001)
    assertTrue("超高应夹到 1:8", tooTall.first.toDouble() / tooTall.second >= 1.0 / 8.0 - 1e-9)
    assertTrue("超高仍出满", tooTall.first.toLong() * tooTall.second.toLong() >= qwenTurbo.maxPixels * 97 / 100)

    val capped = ModelCatalog.outputSizeForMax(qwenTurbo, 100.0, capLongSide = true)
    assertTrue("单边模式长边不超 2048", maxOf(capped.first, capped.second) <= 2048)
  }

  @Test
  fun `夹取结果再夹一次不变`() {
    for (spec in ModelCatalog.imageModels) {
      val once = ModelCatalog.clampOutputSize(spec, 3200, 2560)
      val twice = ModelCatalog.clampOutputSize(spec, once.first, once.second)
      assertEquals(once, twice)
    }
  }

  @Test
  fun `参考图与出图共用同一组尺寸且出满档位`() {
    // 修复前：参考图按长边压缩（Qwen 9:16 只有 1152x2048），出图按 maxPixels 出满。
    // 现在两者都走 syncedSize，UI 上「参考图」与「出图」应显示同一组宽高。
    val sources = listOf(1000 to 1000, 1664 to 2512, 4032 to 3024, 1080 to 2400, 3000 to 1000)
    for (spec in ModelCatalog.imageModels) {
      for ((w, h) in sources) {
        val synced = ModelCatalog.syncedSize(spec, w, h)
        val direct = ModelCatalog.outputSizeForMax(spec, w.toDouble() / h)
        val label = "${spec.id} src=${w}x${h} -> ${synced.first}x${synced.second}"
        assertEquals("$label 参考图与出图尺寸必须完全一致", direct, synced)
        assertEquals("$label 宽 16 对齐", 0, synced.first % 16)
        assertEquals("$label 高 16 对齐", 0, synced.second % 16)
        val pixels = synced.first.toLong() * synced.second
        assertTrue("$label 像素应不超 max ${spec.maxPixels}", pixels <= spec.maxPixels)
        assertTrue("$label 应出满 97% 以上", pixels * 100 >= spec.maxPixels * 97)
      }
    }
  }

  @Test
  fun `区域编辑模型只包含Seedream5-0的Pro与Flash`() {
    assertEquals(
      listOf("doubao-seedream-5-0-pro-260628", "doubao-seedream-5-0-flash-260915"),
      ModelCatalog.regionEditModels.map { it.id },
    )
    assertTrue(ModelCatalog.regionEditModels.all { it.supportsRegionEdit })
    assertTrue(
      "默认区域编辑模型必须支持区域编辑",
      ModelCatalog.imageModel(ModelCatalog.defaultRegionEditModelId)!!.supportsRegionEdit,
    )
    // Qwen 与 Seedream 4.x / 5.5 都不支持框选交互编辑
    assertTrue(!qwenTurbo.supportsRegionEdit)
    assertTrue(!seedream40.supportsRegionEdit)
    assertTrue(!ModelCatalog.imageModel("doubao-seedream-5-5-261028")!!.supportsRegionEdit)
  }

  @Test
  fun `同步尺寸只取决于宽高比与原图绝对尺寸无关`() {
    for (spec in ModelCatalog.imageModels) {
      assertEquals(
        "${spec.id} 同比例不同分辨率应得到同一组尺寸",
        ModelCatalog.syncedSize(spec, 1000, 1500),
        ModelCatalog.syncedSize(spec, 2000, 3000),
      )
      assertEquals(
        "${spec.id} 同一组尺寸再算一次不变",
        ModelCatalog.syncedSize(spec, 1664, 2512),
        ModelCatalog.syncedSize(
          spec,
          ModelCatalog.syncedSize(spec, 1664, 2512).first,
          ModelCatalog.syncedSize(spec, 1664, 2512).second,
        ),
      )
    }
  }
}
