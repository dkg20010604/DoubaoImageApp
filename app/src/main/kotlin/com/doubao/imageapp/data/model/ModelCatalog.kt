package com.doubao.imageapp.data.model

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ImageProvider { ARK, QWEN }

data class ImageModelSpec(
  val id: String,
  val label: String,
  val supportsImageInput: Boolean,
  val maxImages: Int,
  val minPixels: Long,
  val maxPixels: Long,
  val minAspect: Double,
  val maxAspect: Double,
  val maxInputImageBytes: Long,
  val supportedSizes: List<String>, // 档位写法，如 ["1K","2K","4K"]；空 = 只支持显式宽高
  // 以下字段放末尾并带默认值，保证既有位置参数调用不被破坏
  val provider: ImageProvider = ImageProvider.ARK,
  val supportsNegativePrompt: Boolean = false,
  /** 是否支持 background=transparent（输出带 Alpha 的 PNG），目前 Seedream 5.5 */
  val supportsTransparent: Boolean = false,
  /** 参考图（输入图）长边上限：0 = 不限长边，按 8MP 像素上限处理；>0 = 压到这个长边 */
  val referenceLongSide: Int = 0,
  /**
   * 是否支持框选区域编辑（交互编辑）：把 <bbox> 归一化坐标写进 prompt，模型只改框内。
   * 目前只有 Seedream 5.0 Pro / Flash 的官方交互编辑文档明确支持，Qwen 与 4.x 不支持。
   */
  val supportsRegionEdit: Boolean = false,
)

data class ChatModelSpec(
  val id: String,
  val label: String,
  val baseUrl: String,
  val supportsVision: Boolean,
  val supportsJsonMode: Boolean,
  val defaultDetail: String, // "low" / "high" / "original" / "auto"
  val maxImageSide: Int,
)

object ModelCatalog {
  /** 输出尺寸对齐粒度：两条边都必须是它的倍数 */
  const val OUTPUT_ALIGN = 16

  private const val MB = 1024L * 1024L
  private const val ARK_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3"
  private const val DEEPSEEK_BASE_URL = "https://api.deepseek.com"

  private const val QWEN_MAX_PIXELS = 4_194_304L
  private const val QWEN_MIN_PIXELS = 262_144L

  /**
   * 可选生图模型（默认第一个 Qwen，Ark 的 Seedream 4.0 作为「要 8MP 输出」的可选档）。
   * 顺序即 UI 下拉顺序。
   */
  val imageModels: List<ImageModelSpec> = listOf(
    // ---------- 阿里云百炼 Qwen（默认 provider：按量后付费、余额不过期） ----------
    // 官方（2026-12）当前只提供 4 个 qwen-image 模型：3.0-pro / 3.0 / 2.1-pro / 2.1-turbo。
    // negative_prompt 仅 3.0 系列支持，2.1 系列必须设为 false。
    ImageModelSpec(
      id = "qwen-image-3.0-pro",
      label = "千问 3.0 Pro（中文排版强·支持负向词）",
      supportsImageInput = true,
      maxImages = 3,
      minPixels = QWEN_MIN_PIXELS,
      maxPixels = QWEN_MAX_PIXELS,
      minAspect = 1.0 / 8.0,
      maxAspect = 8.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = emptyList(),
      provider = ImageProvider.QWEN,
      supportsNegativePrompt = true,
      referenceLongSide = 2048,
    ),
    ImageModelSpec(
      id = "qwen-image-3.0",
      label = "千问 3.0（支持负向词）",
      supportsImageInput = true,
      maxImages = 3,
      minPixels = QWEN_MIN_PIXELS,
      maxPixels = QWEN_MAX_PIXELS,
      minAspect = 1.0 / 8.0,
      maxAspect = 8.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = emptyList(),
      provider = ImageProvider.QWEN,
      supportsNegativePrompt = true,
      referenceLongSide = 2048,
    ),
    ImageModelSpec(
      id = "qwen-image-2.1-turbo",
      label = "千问 2.1 Turbo（最便宜·默认）",
      supportsImageInput = true,
      maxImages = 10,
      minPixels = QWEN_MIN_PIXELS,
      maxPixels = QWEN_MAX_PIXELS,
      minAspect = 1.0 / 8.0,
      maxAspect = 8.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = emptyList(),
      provider = ImageProvider.QWEN,
      supportsNegativePrompt = false,
      referenceLongSide = 2048,
    ),
    ImageModelSpec(
      id = "qwen-image-2.1-pro",
      label = "千问 2.1 Pro（画质更好）",
      supportsImageInput = true,
      maxImages = 10,
      minPixels = QWEN_MIN_PIXELS,
      maxPixels = QWEN_MAX_PIXELS,
      minAspect = 1.0 / 8.0,
      maxAspect = 8.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = emptyList(),
      provider = ImageProvider.QWEN,
      supportsNegativePrompt = false,
      referenceLongSide = 2048,
    ),


    // ---------- 火山方舟 Seedream（可选第二 provider，要 8MP 输出时用） ----------
    ImageModelSpec(
      id = "doubao-seedream-4-0-260415",
      label = "Seedream 4.0（8MP 输出）",
      supportsImageInput = true,
      maxImages = 14,
      minPixels = 921_600,
      maxPixels = 16_777_216,
      minAspect = 1.0 / 16.0,
      maxAspect = 16.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = listOf("1K", "2K", "4K"),
      provider = ImageProvider.ARK,
      supportsNegativePrompt = false,
      referenceLongSide = 0, // 不限长边，走 8MP 像素上限
    ),
    // Seedream 4.5（doubao-seedream-4-5-251128）与 5.0-lite 已于 2026-11-24 14:00
    // 随方舟第 10 批模型下线公告停止服务，调用必然 404，故不接入；旧设置经
    // LEGACY_IMAGE_MODEL_IDS 归一到仍可用的型号。
    // ---------- Seedream 5.0 系列（下线批次后仅存 Pro / Flash） ----------
    // 官方《图片生成 API》：图片生成场景档位 1K / 1.5K / 2K（默认 2K）；
    // 显式宽高须同时满足总像素 [921600, 4624220] 与宽高比 [1/16, 16]。
    // 2K 参考尺寸：1:1 2048x2048、9:16 1584x2816、16:9 2816x1584。
    ImageModelSpec(
      id = "doubao-seedream-5-0-pro-260628",
      label = "Seedream 5.0 Pro（2K·精准编辑）",
      supportsImageInput = true,
      maxImages = 10,
      minPixels = 921_600,
      maxPixels = 4_624_220,
      minAspect = 1.0 / 16.0,
      maxAspect = 16.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = listOf("1K", "1.5K", "2K"),
      provider = ImageProvider.ARK,
      supportsNegativePrompt = false,
      supportsTransparent = true,
      supportsRegionEdit = true,
    ),
    ImageModelSpec(
      id = "doubao-seedream-5-0-flash-260915",
      label = "Seedream 5.0 Flash（2K·快速低价）",
      supportsImageInput = true,
      maxImages = 10,
      minPixels = 921_600,
      maxPixels = 4_624_220,
      minAspect = 1.0 / 16.0,
      maxAspect = 16.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = listOf("1K", "1.5K", "2K"),
      provider = ImageProvider.ARK,
      supportsNegativePrompt = false,
      supportsTransparent = true,
      supportsRegionEdit = true,
    ),
    ImageModelSpec(
      id = "doubao-seedream-5-5-261028",
      label = "Seedream 5.5（可透明背景·8.3MP）",
      supportsImageInput = true,
      maxImages = 10,
      minPixels = 921_600,
      maxPixels = 8_294_400,
      minAspect = 1.0 / 16.0,
      maxAspect = 16.0,
      maxInputImageBytes = 10 * MB,
      supportedSizes = listOf("1K", "2K", "4K"),
      provider = ImageProvider.ARK,
      supportsNegativePrompt = false,
      supportsTransparent = true,
    ),

  )

  val chatModels: List<ChatModelSpec> = listOf(
    // 只保留一个增强模型：DeepSeek V4.1 Flash（原生支持读图）。
    // 换厂家（官方 / OpenRouter / OpenCode / 中转站 / 自建）走设置里的「自定义增强模型」。
    ChatModelSpec(
      id = "deepseek-flash",
      label = "DeepSeek V4.1 Flash（支持读图）",
      baseUrl = DEEPSEEK_BASE_URL,
      supportsVision = true,
      supportsJsonMode = true,
      defaultDetail = "high",
      maxImageSide = 2048,
    ),
  )

  /** 默认生图走百炼 Qwen（按量后付费、余额不过期）；Ark 为可选第二 provider */
  val defaultImageModelId: String = "qwen-image-2.1-turbo"

  /** 支持框选区域编辑（交互编辑）的模型：Seedream 5.0 Pro / Flash */
  val regionEditModels: List<ImageModelSpec> = imageModels.filter { it.supportsRegionEdit }

  /** 遮罩修改默认模型：框选编辑官方示例用的就是 5.0 Pro */
  val defaultRegionEditModelId: String = "doubao-seedream-5-0-pro-260628"

  /** 默认增强模型必须支持视觉，否则读不到参考图 */
  val defaultChatModelId: String = "deepseek-flash"

  fun imageModel(id: String): ImageModelSpec? {
    val canonical = canonicalImageModelId(id)
    return imageModels.firstOrNull { it.id == canonical }
  }

  /** 胶囊上用的短名：同系列不同型号必须能区分开；先归一历史 ID，避免旧设置显示已下线的型号 */
  fun imageModelShortName(id: String): String = when (canonicalImageModelId(id)) {
    "qwen-image-3.0" -> "Qwen3.0"
    "qwen-image-3.0-pro" -> "Qwen3.0P"
    "qwen-image-2.1-turbo" -> "Qwen2.1T"
    "qwen-image-2.1-pro" -> "Qwen2.1P"
    "doubao-seedream-4-0-260415" -> "SD4.0"
    "doubao-seedream-5-0-pro-260628" -> "SD5.0P"
    "doubao-seedream-5-0-flash-260915" -> "SD5.0F"
    "doubao-seedream-5-5-261028" -> "SD5.5"
    else -> imageModel(id)?.label?.take(8) ?: id
  }

  /** 旧 ID → 新 ID 的兼容映射；用户已保存的设置/历史记录不会因模型 ID 更新而失效 */
  private val LEGACY_IMAGE_MODEL_IDS = mapOf(
    "doubao-seedream-4-0-250828" to "doubao-seedream-4-0-260415",
    // 4.5 已下线，不再有官方替代型号；落到实测可用、同为 16MP 档的 4.0
    "doubao-seedream-4-5-251128" to "doubao-seedream-4-0-260415",
    // 5.0-lite 同批下线，官方建议迁移到 5.0 Pro
    "doubao-seedream-5-0-260128" to "doubao-seedream-5-0-pro-260628",
    "doubao-seedream-5-0-lite-260128" to "doubao-seedream-5-0-pro-260628",
    "qwen-image-2.0" to "qwen-image-2.1-turbo",
    "qwen-image-2.0-pro" to "qwen-image-2.1-pro",
  )

  /** 把历史 ID 归一到当前有效 ID；未命中则原样返回 */
  fun canonicalImageModelId(id: String): String = LEGACY_IMAGE_MODEL_IDS[id] ?: id

  fun chatModel(id: String): ChatModelSpec? = chatModels.firstOrNull { it.id == id }

  fun imageModelsOf(provider: ImageProvider): List<ImageModelSpec> =
    imageModels.filter { it.provider == provider }

  /**
   * 按模型档位出满：以 [spec] 的 maxPixels 为目标，保持 [aspect]（宽/高），
   * 算出一组 16 对齐的宽高。
   *
   * 与 [clampOutputSize] 的区别：后者**保持输入的像素量**（只是夹进区间），
   * 本函数**把像素量撑到上限**。
   *
   * 计算：w = sqrt(maxPixels × aspect)，h = sqrt(maxPixels ÷ aspect)，
   * 再交给 [clampOutputSize] 做 16 对齐与区间修正（实际为上限的 98.6%–100%）。
   *
   * [capLongSide] 为 true 时额外把长边夹到 sqrt(maxPixels)、短边等比回缩，开启后
   * 竖图不再出满 maxPixels。**注意：这不是官方硬限制**（2026-12-09 真机实测更正）——
   * 官方约束只有「总像素 921600..8294400 + 宽高比 1/16..16」，2160x3840 是官方列举的
   * 合法 4K 9:16 尺寸；Qwen 长边 2512、SD4.0 长边 5008 均已出图成功。
   * 该参数仅作 A/B 对比保留，默认 false = 纯按像素出满。
   */
  fun outputSizeForMax(
    spec: ImageModelSpec,
    aspect: Double,
    capLongSide: Boolean = false,
  ): Pair<Int, Int> {
    val minAspect = if (spec.minAspect > 0.0) spec.minAspect else 1.0 / 16.0
    val maxAspect = if (spec.maxAspect >= minAspect) spec.maxAspect else 16.0
    val safeAspect = if (aspect.isFinite() && aspect > 0.0) {
      aspect.coerceIn(minAspect, maxAspect)
    } else {
      1.0
    }
    val pixels = spec.maxPixels.coerceAtLeast(spec.minPixels.coerceAtLeast(1L)).toDouble()
    var w = sqrt(pixels * safeAspect)
    var h = sqrt(pixels / safeAspect)

    if (capLongSide) {
      val maxSide = sqrt(pixels)
      val longSide = maxOf(w, h)
      if (longSide > maxSide) {
        val scale = maxSide / longSide
        w *= scale
        h *= scale
      }
      // 不能走 clampOutputSize：它会按 minPixels 把回缩后的尺寸重新撑大，
      // 导致单边再次超限。
      val align = OUTPUT_ALIGN
      val alignedW = max(align, alignDown(w, align))
      val alignedH = max(align, alignDown(h, align))
      return alignedW to alignedH
    }

    return clampOutputSize(spec, w.roundToInt(), h.roundToInt())
  }

  /**
   * 参考图与出图**共用**的一组尺寸：按裁切后的源比例，按档位出满 maxPixels。
   *
   * 之前参考图按模型长边压缩（Qwen 2048 / Ark 8MP 等效），出图按 maxPixels 出满，
   * 导致「发送像素 < 出图像素」。现在两者都走 [outputSizeForMax]，保证像素量同步，
   * 且 UI 上「参考图」与「出图」显示同一组宽高。
   */
  fun syncedSize(spec: ImageModelSpec, sourceWidth: Int, sourceHeight: Int): Pair<Int, Int> {
    val aspect = sourceWidth.toDouble() / sourceHeight.coerceAtLeast(1).toDouble()
    return outputSizeForMax(spec, aspect)
  }

  fun clampOutputSize(spec: ImageModelSpec, width: Int, height: Int): Pair<Int, Int> {
    val align = OUTPUT_ALIGN
    val minAspect = if (spec.minAspect > 0.0) spec.minAspect else 1.0 / 16.0
    val maxAspect = if (spec.maxAspect >= minAspect) spec.maxAspect else 16.0
    val maxPixels = max(spec.maxPixels, spec.minPixels.coerceAtLeast(1L))
    val minPixels = spec.minPixels.coerceIn(1L, maxPixels)

    if (width >= align && height >= align &&
      width % align == 0 && height % align == 0 &&
      width.toLong() * height.toLong() in minPixels..maxPixels &&
      width.toDouble() / height.toDouble() in minAspect..maxAspect
    ) {
      return width to height
    }

    val reqW = width.coerceAtLeast(1).toDouble()
    val reqH = height.coerceAtLeast(1).toDouble()
    val aspect = (reqW / reqH).coerceIn(minAspect, maxAspect)
    val pixels = (reqW * reqH).coerceIn(minPixels.toDouble(), maxPixels.toDouble())

    var w = alignDown(sqrt(pixels * aspect), align)
    var h = alignDown(sqrt(pixels / aspect), align)

    // 收尾修复：逐档 16 调整到同时满足像素区间、宽高比区间
    repeat(MAX_REPAIR_STEPS) {
      val px = w.toLong() * h.toLong()
      val asp = w.toDouble() / h.toDouble()
      when {
        // 超上限：收长边（宽高比会向 1 靠拢，始终落在区间内）
        px > maxPixels -> if (w >= h) w -= align else h -= align
        asp > maxAspect -> h += align
        asp < minAspect -> w += align
        px < minPixels -> if (w <= h) w += align else h += align
        else -> return w to h
      }
      if (w < align || h < align) return squareFallback(minPixels, maxPixels, align)
    }
    return squareFallback(minPixels, maxPixels, align)
  }

  private const val MAX_REPAIR_STEPS = 8192

  private fun alignDown(value: Double, align: Int): Int {
    if (!value.isFinite() || value <= 0.0) return align
    val steps = floor(value / align).toLong().coerceIn(0L, 1_000_000L)
    val aligned = steps * align
    return max(aligned, align.toLong()).toInt()
  }

  private fun squareFallback(minPixels: Long, maxPixels: Long, align: Int): Pair<Int, Int> {
    var side = alignDown(sqrt(maxPixels.toDouble()), align)
    while (side > align && side.toLong() * side > maxPixels) side -= align
    while (side.toLong() * side < minPixels) side += align
    return side to side
  }
}
