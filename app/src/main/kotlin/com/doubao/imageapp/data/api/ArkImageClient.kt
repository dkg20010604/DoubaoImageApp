package com.doubao.imageapp.data.api

import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImageGenRequest(
  val modelId: String,
  val prompt: String,
  val referenceJpegBase64: List<String>, // 每项纯 base64
  val size: String, // "宽x高" 或 "2K"
  val responseFormat: String = "url", // "url" | "b64_json"
  val watermark: Boolean = false,
  /** 仅部分模型（Qwen 3.0 系列）支持；Ark 侧忽略 */
  val negativePrompt: String = "",
  /** 透明通道模式：""（不传）/ "transparent" / "opaque"，仅 Seedream 5.x 支持 */
  val background: String = "",
  /** 输出格式：""（不传）/ "png" / "jpeg" */
  val outputFormat: String = "",
  /** 参考图 data URL 里的真实 MIME：随输入图编码走，默认 image/jpeg */
  val referenceMime: String = "image/jpeg",
)

data class GeneratedImage(val url: String?, val b64Json: String?, val actualSize: String?)

/** 豆包 Seedream 文生图 / 图生图 */
class ArkImageClient(private val client: ChatClient) {

  suspend fun generate(
    req: ImageGenRequest,
    apiKey: String,
    baseUrl: String,
  ): ApiResult<GeneratedImage> = withContext(Dispatchers.IO) {
    generateInternal(req, apiKey, baseUrl)
  }

  /** 解码/切块这类 CPU + 内存操作也在 IO 线程，避免调用方在主线程直接 await 时抖动 */
  private suspend fun generateInternal(
    req: ImageGenRequest,
    apiKey: String,
    baseUrl: String,
  ): ApiResult<GeneratedImage> {
    val url = joinUrl(baseUrl, ArkImageRequest.PATH)
    val references = req.referenceJpegBase64
      .map { it.base64Compact() }
      .filter { it.isNotEmpty() }

    val raw: ApiResult<String> = when (references.size) {
      0 -> client.postJson(url, apiKey, ArkImageRequest.buildBody(req), TIMEOUT_SECONDS)
      1 -> {
        // 单图走真流式：prefix + 分块编码的图片字节 + suffix，内存里不出现完整 base64 副本
        val bytes = decodeBase64OrNull(references.first())
        if (bytes == null) {
          return ApiResult.Err(0, "参考图不是合法的 base64 数据")
        }
        client.postJsonStreaming(
          url = url,
          apiKey = apiKey,
          prefix = ArkImageRequest.bodyPrefixWithImage(req),
          base64Chunks = bytes.chunked(),
          suffix = ArkImageRequest.BODY_SUFFIX_WITH_IMAGE,
          timeoutSeconds = TIMEOUT_SECONDS,
        )
      }
      else -> {
        // 多图：每张独立编码，片段之间插 JSON 分隔符
        val parts = ArrayList<JsonPart>(references.size * 2 + 2)
        parts.add(JsonPart.Text(ArkImageRequest.bodyPrefixWithImage(req)))
        references.forEachIndexed { index, encoded ->
          if (index > 0) {
            parts.add(JsonPart.Text(ArkImageRequest.dataUrlSeparator(req.referenceMime)))
          }
          val bytes = decodeBase64OrNull(encoded)
            ?: return ApiResult.Err(0, "第 " + (index + 1) + " 张参考图不是合法的 base64 数据")
          parts.add(JsonPart.Base64(listOf(bytes)))
        }
        parts.add(JsonPart.Text(ArkImageRequest.BODY_SUFFIX_WITH_IMAGE))
        client.postJsonParts(url, apiKey, parts, TIMEOUT_SECONDS)
      }
    }

    return when (raw) {
      is ApiResult.Ok -> ImageResponseParser.parse(raw.value)
      is ApiResult.Err -> raw
    }
  }

  private fun decodeBase64OrNull(encoded: String): ByteArray? = runCatching {
    Base64.getDecoder().decode(encoded)
  }.recoverCatching {
    Base64.getMimeDecoder().decode(encoded)
  }.getOrNull()?.takeIf { it.isNotEmpty() }

  companion object {
    /** 4K 生图官方建议 10–30s，给足 180s */
    const val TIMEOUT_SECONDS = 180L
  }
}

/** 生图请求体拼装：先文本字段，`image` 放最后，便于流式拼装 */
internal object ArkImageRequest {

  const val PATH = "/images/generations"
  const val BODY_SUFFIX_WITH_IMAGE = "\"]}"
  /** 默认（JPEG）分隔符，保留供单测与默认路径使用 */
  const val IMAGE_SEPARATOR = "\",\"data:image/jpeg;base64,"

  private const val PNG_MIME = "image/png"
  private const val JPEG_MIME = "image/jpeg"

  /** data URL 前缀按参考图真实编码走：透明背景用 PNG，其余一律 JPEG */
  fun dataUrlPrefix(mime: String): String =
    "data:${if (mime == PNG_MIME) PNG_MIME else JPEG_MIME};base64,"

  fun dataUrlSeparator(mime: String): String = "\",\"" + dataUrlPrefix(mime)

  /** 无参考图：整段 JSON 直接发 */
  fun buildBody(req: ImageGenRequest): String = StringBuilder(512).apply {
    append(fieldsJson(req))
    append('}')
  }.toString()

  /** 有参考图：写到 `"image":["data:image/jpeg;base64,` 为止 */
  fun bodyPrefixWithImage(req: ImageGenRequest): String = StringBuilder(512).apply {
    append(fieldsJson(req))
    append(",\"image\":[\"").append(dataUrlPrefix(req.referenceMime))
  }.toString()

  private fun fieldsJson(req: ImageGenRequest): String = StringBuilder(512).apply {
    append('{')
    append("\"model\":").append(jsonQuote(req.modelId))
    append(",\"prompt\":").append(jsonQuote(req.prompt))
    append(",\"size\":").append(jsonQuote(req.size))
    append(",\"response_format\":").append(jsonQuote(req.responseFormat))
    append(",\"watermark\":").append(req.watermark)
    if (req.background.isNotBlank()) {
      append(",\"background\":").append(jsonQuote(req.background))
    }
    if (req.outputFormat.isNotBlank()) {
      append(",\"output_format\":").append(jsonQuote(req.outputFormat))
    }
  }.toString()
}

/** 生图响应解析：data[0].url / data[0].b64_json / data[0].size，error 优先 */
internal object ImageResponseParser {

  fun parse(rawBody: String): ApiResult<GeneratedImage> {
    val root = MiniJson.parseOrNull(rawBody).asObjectMap()
    if (root.isEmpty()) {
      return ApiResult.Err(0, "生图接口返回的不是合法 JSON", rawBody.snapshot())
    }

    val error = root.childObject("error")
    if (error.isNotEmpty()) {
      val message = error.text("message", "msg") ?: "生图失败"
      return ApiResult.Err(error.number("code")?.toInt() ?: 0, message, rawBody.snapshot())
    }

    val dataNode = root.array("data")?.firstOrNull().asObjectMap()
    if (dataNode.isEmpty()) {
      val topMessage = root.text("message", "msg")
      val code = root.number("code")?.toInt() ?: 0
      return if (!topMessage.isNullOrBlank()) {
        ApiResult.Err(code, topMessage, rawBody.snapshot())
      } else {
        ApiResult.Err(code, "生图响应缺少 data", rawBody.snapshot())
      }
    }

    val inlineError = dataNode.childObject("error")
    if (inlineError.isNotEmpty()) {
      val message = inlineError.text("message", "msg") ?: "生图失败"
      return ApiResult.Err(inlineError.number("code")?.toInt() ?: 0, message, rawBody.snapshot())
    }

    val url = dataNode.text("url")
    val b64 = dataNode.text("b64_json", "b64Json")
    if (url == null && b64 == null) {
      return ApiResult.Err(0, "生图响应里既没有 url 也没有 b64_json", rawBody.snapshot())
    }
    // Ark 放在 data[0].size；Qwen 放在 usage.output_width/output_height
    val actualSize = dataNode.text("size") ?: usageSize(root)
    return ApiResult.Ok(GeneratedImage(url = url, b64Json = b64, actualSize = actualSize))
  }

  private fun usageSize(root: Map<String, Any?>): String? {
    val usage = root.childObject("usage")
    val width = usage.number("output_width")?.toInt()
    val height = usage.number("output_height")?.toInt()
    return if (width != null && height != null && width > 0 && height > 0) {
      width.toString() + "x" + height.toString()
    } else {
      null
    }
  }
}
