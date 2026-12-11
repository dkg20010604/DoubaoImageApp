package com.doubao.imageapp.data.api

import com.doubao.imageapp.data.model.ImageModelSpec
import com.doubao.imageapp.data.model.ModelCatalog
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 阿里云百炼（DashScope）千问图像生成 / 编辑。
 *
 * 严格按官方文档实现（2026-12）：
 * - 同步接口：`POST {base}/api/v1/services/aigc/multimodal-generation/generation`
 *   （老域名 https://dashscope.aliyuncs.com 仍可用；新业务空间域名为
 *   https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com）
 * - 请求体是「多模态对话」结构：
 *   `{"model":"qwen-image-2.0-pro","input":{"messages":[{"role":"user","content":[{"image":"data:image/jpeg;base64,..."},{"text":"..."}]}]},"parameters":{...}}`
 * - `parameters.size` 用 `宽*高`（星号），总像素 512*512 ~ 2048*2048
 * - `parameters.prompt_extend` 默认 true（服务端会改写提示词），我们显式关掉
 * - `parameters.watermark` 默认 false
 * - 图生图：content 里先放 1–3 张 image，再放一个 text
 */
class QwenImageClient(private val client: ChatClient) {

  suspend fun generate(
    req: ImageGenRequest,
    apiKey: String,
    baseUrl: String,
  ): ApiResult<GeneratedImage> = withContext(Dispatchers.IO) {
    generateInternal(req, apiKey, baseUrl)
  }

  private suspend fun generateInternal(
    req: ImageGenRequest,
    apiKey: String,
    baseUrl: String,
  ): ApiResult<GeneratedImage> {
    val effectiveBase = baseUrl.trim().ifEmpty { DEFAULT_BASE_URL }
    val url = joinUrl(effectiveBase, QwenImageRequest.PATH)
    val spec = ModelCatalog.imageModel(req.modelId)
    val references = req.referenceJpegBase64
      .map { it.base64Compact() }
      .filter { it.isNotEmpty() }

    val raw: ApiResult<String> = when (references.size) {
      0 -> client.postJson(
        url = url,
        apiKey = apiKey,
        bodyJson = QwenImageRequest.buildBody(req, spec),
        timeoutSeconds = TIMEOUT_SECONDS,
      )
      1 -> {
        val bytes = decodeBase64OrNull(references.first())
          ?: return ApiResult.Err(0, "参考图不是合法的 base64 数据")
        client.postJsonStreaming(
          url = url,
          apiKey = apiKey,
          prefix = QwenImageRequest.bodyPrefixWithImage(req, spec),
          base64Chunks = bytes.chunked(),
          suffix = QwenImageRequest.bodySuffix(req, spec),
          timeoutSeconds = TIMEOUT_SECONDS,
        )
      }
      else -> {
        val parts = ArrayList<JsonPart>(references.size * 2 + 2)
        parts.add(JsonPart.Text(QwenImageRequest.bodyPrefixWithImage(req, spec)))
        references.forEachIndexed { index, encoded ->
          if (index > 0) parts.add(JsonPart.Text(QwenImageRequest.dataUrlSeparator(req.referenceMime)))
          val bytes = decodeBase64OrNull(encoded)
            ?: return ApiResult.Err(0, "第 " + (index + 1) + " 张参考图不是合法的 base64 数据")
          parts.add(JsonPart.Base64(listOf(bytes)))
        }
        parts.add(JsonPart.Text(QwenImageRequest.bodySuffix(req, spec)))
        client.postJsonParts(url, apiKey, parts, TIMEOUT_SECONDS)
      }
    }

    return when (raw) {
      is ApiResult.Ok -> QwenImageResponseParser.parse(raw.value)
      is ApiResult.Err -> raw
    }
  }

  private fun decodeBase64OrNull(encoded: String): ByteArray? = runCatching {
    Base64.getDecoder().decode(encoded)
  }.recoverCatching {
    Base64.getMimeDecoder().decode(encoded)
  }.getOrNull()?.takeIf { it.isNotEmpty() }

  companion object {
    /** 同步接口，官方建议客户端给足 600s */
    const val TIMEOUT_SECONDS = 600L

    const val DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com"
  }
}

/** 千问生图请求体拼装（多模态对话结构） */
internal object QwenImageRequest {

  const val PATH = "/api/v1/services/aigc/multimodal-generation/generation"

  /**
   * 多图时两张参考图之间的分隔。
   *
   * DashScope 的 content 是**对象数组**：每个参考图是独立的 `{"image":"data:..."}` 对象，
   * 不能像 Ark 的 `image` 字符串数组那样只闭合字符串。必须先闭合当前对象再开新对象，
   * 否则拼出的 JSON 非法（多图必报 400）。
   */
  /** 默认（JPEG）分隔符，保留供单测与默认路径使用 */
  const val IMAGE_SEPARATOR = "\"},{\"image\":\"data:image/jpeg;base64,"

  private const val PNG_MIME = "image/png"
  private const val JPEG_MIME = "image/jpeg"

  private fun dataUrlPrefix(mime: String): String =
    "data:${if (mime == PNG_MIME) PNG_MIME else JPEG_MIME};base64,"

  fun dataUrlSeparator(mime: String): String = "\"},{\"image\":\"" + dataUrlPrefix(mime)

  /** 无参考图：整段 JSON 一次发出 */
  fun buildBody(req: ImageGenRequest, spec: ImageModelSpec?): String =
    StringBuilder(768).apply {
      append(prefixJson(req, spec))
      append("{\"text\":").append(jsonQuote(req.prompt)).append('}')
      append("]}]}")
      append(parametersJson(req, spec))
      append('}')
    }.toString()

  /** 有参考图：写到 `"content":[{"image":"data:image/jpeg;base64,` 为止（后面接 base64 分块） */
  fun bodyPrefixWithImage(req: ImageGenRequest, spec: ImageModelSpec?): String =
    StringBuilder(768).apply {
      append(prefixJson(req, spec))
      append("{\"image\":\"").append(dataUrlPrefix(req.referenceMime))
    }.toString()

  /** 参考图之后：补 text 与 parameters，收尾 */
  fun bodySuffix(req: ImageGenRequest, spec: ImageModelSpec?): String =
    StringBuilder(768).apply {
      append("\"},")
      append("{\"text\":").append(jsonQuote(req.prompt)).append('}')
      append("]}]}")
      append(parametersJson(req, spec))
      append('}')
    }.toString()

  private fun prefixJson(req: ImageGenRequest, spec: ImageModelSpec?): String =
    StringBuilder(512).apply {
      append('{')
      append("\"model\":").append(jsonQuote(req.modelId))
      append(",\"input\":{\"messages\":[{\"role\":\"user\",\"content\":[")
    }.toString()

  /** `,"parameters":{...}`（含右花括号由调用方补） */
  private fun parametersJson(req: ImageGenRequest, spec: ImageModelSpec?): String =
    StringBuilder(384).apply {
      append(",\"parameters\":{")
      // 官方要求 宽*高（星号）
      append("\"size\":").append(jsonQuote(req.size.replace('x', '*')))
      append(",\"n\":1")
      append(",\"watermark\":").append(req.watermark)
      // 默认 true 会改写我们挑中的提示词，必须关
      append(",\"prompt_extend\":false")
      // 官方默认 true；仅在 prompt_extend=true 时生效，这里显式关掉与能力对齐
      append(",\"enable_thinking\":false")
      if (spec != null && spec.supportsNegativePrompt && req.negativePrompt.isNotBlank()) {
        append(",\"negative_prompt\":").append(jsonQuote(req.negativePrompt))
      }
      append('}')
    }.toString()
}

/**
 * 千问同步响应解析。
 *
 * 官方同步返回：
 * `{"output":{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":[{"image":"https://...png"}]}}]},
 *   "usage":{"width":..,"height":..,"image_count":1},"request_id":".."}`
 * 也兼容异步任务式返回（`output.results[].url`）与错误结构。
 */
internal object QwenImageResponseParser {

  fun parse(rawBody: String): ApiResult<GeneratedImage> {
    val root = MiniJson.parseOrNull(rawBody).asObjectMap()
    if (root.isEmpty()) {
      return ApiResult.Err(0, "生图接口返回的不是合法 JSON", rawBody.snapshot())
    }

    root.childObject("error").text("message", "msg")?.takeIf { it.isNotBlank() }?.let {
      return ApiResult.Err(0, it, rawBody.snapshot())
    }
    // DashScope 原生错误：{"code":"...","message":"..."}
    val nativeCode = root.text("code")
    val nativeMessage = root.text("message", "msg")
    if (!nativeCode.isNullOrBlank() && !nativeMessage.isNullOrBlank()) {
      return ApiResult.Err(0, nativeMessage, rawBody.snapshot())
    }

    val output = root.childObject("output")

    // 1) 同步结构：output.choices[0].message.content[].image
    val content = output.array("choices")
      ?.firstOrNull()
      ?.asObjectMap()
      ?.childObject("message")
      ?.array("content")
    val imageUrl = content
      ?.asSequence()
      ?.mapNotNull { it.asObjectMap().text("image", "url") }
      ?.firstOrNull { it.isNotBlank() }

    // 2) 异步结构：output.results[].url
    val resultUrl = output.array("results")
      ?.firstOrNull()
      ?.asObjectMap()
      ?.text("url")

    val url = imageUrl ?: resultUrl
    if (url == null) {
      return ApiResult.Err(0, "生图响应里没有图片地址", rawBody.snapshot())
    }

    val usage = root.childObject("usage")
    val width = usage.number("width", "output_width")?.toInt()
    val height = usage.number("height", "output_height")?.toInt()
    val sizeText = if (width != null && height != null && width > 0 && height > 0) {
      width.toString() + "x" + height.toString()
    } else {
      null
    }

    return ApiResult.Ok(
      GeneratedImage(url = url, b64Json = null, actualSize = sizeText),
    )
  }
}
