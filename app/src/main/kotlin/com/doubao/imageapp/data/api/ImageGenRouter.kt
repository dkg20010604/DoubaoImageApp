package com.doubao.imageapp.data.api

import com.doubao.imageapp.data.model.ImageModelSpec
import com.doubao.imageapp.data.model.ImageProvider
import com.doubao.imageapp.data.model.ModelCatalog

/**
 * 生图路由：按 [ImageModelSpec.provider] 分发到对应客户端，并先把 size 夹到该模型允许区间。
 *
 * 这一层很薄，但有个必须做的事：把 "2K"/"1024x1024" 统一成显式宽高再夹取，
 * 否则 8MP 的请求会原样打到 Qwen（上限 4_194_304）上吃 400。
 */
class ImageGenRouter(
  private val ark: ArkImageClient,
  private val qwen: QwenImageClient,
) {

  suspend fun generate(
    spec: ImageModelSpec,
    req: ImageGenRequest,
    apiKey: String,
    baseUrl: String,
  ): ApiResult<GeneratedImage> {
    val prepared = prepare(spec, req)
    return when (spec.provider) {
      ImageProvider.ARK -> ark.generate(
        req = prepared,
        apiKey = apiKey,
        baseUrl = baseUrl.trim().ifEmpty { ARK_DEFAULT_BASE_URL },
      )
      ImageProvider.QWEN -> qwen.generate(
        req = prepared,
        apiKey = apiKey,
        baseUrl = baseUrl.trim().ifEmpty { QwenImageClient.DEFAULT_BASE_URL },
      )
    }
  }

  /** size 统一成 "宽x高"，并夹进该模型允许的像素/比例区间、16 对齐 */
  internal fun prepare(spec: ImageModelSpec, req: ImageGenRequest): ImageGenRequest {
    val requested = ImageSizeParser.parse(req.size) ?: ImageSizeParser.defaultSize(spec)
    val (width, height) = ModelCatalog.clampOutputSize(spec, requested.first, requested.second)
    return req.copy(size = width.toString() + "x" + height.toString())
  }

  companion object {
    const val ARK_DEFAULT_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3"
  }
}

/** size 字符串解析："2048x2048" / "2048×2048" / "2048*2048" / "2K" */
internal object ImageSizeParser {

  private val EXPLICIT = Regex("""^(\d{2,5})\s*[xX×*✕]\s*(\d{2,5})$""")

  private val TIERS = mapOf(
    "1K" to 1024,
    "2K" to 2048,
    "3K" to 3072,
    "4K" to 4096,
  )

  fun parse(size: String): Pair<Int, Int>? {
    val text = size.trim()
    if (text.isEmpty()) return null
    EXPLICIT.matchEntire(text)?.let { match ->
      val width = match.groupValues[1].toIntOrNull() ?: return null
      val height = match.groupValues[2].toIntOrNull() ?: return null
      if (width > 0 && height > 0) return width to height
    }
    val side = TIERS[text.uppercase()] ?: return null
    return side to side
  }

  /** 解析不出来时的兜底：按模型最小像素给一个正方形 */
  fun defaultSize(spec: ImageModelSpec): Pair<Int, Int> {
    val side = kotlin.math.ceil(kotlin.math.sqrt(spec.minPixels.toDouble())).toInt()
    return side to side
  }
}
