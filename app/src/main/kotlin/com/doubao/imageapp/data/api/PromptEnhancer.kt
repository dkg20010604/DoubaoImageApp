package com.doubao.imageapp.data.api

import com.doubao.imageapp.data.model.ChatModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一次增强请求：用户需求 + 参考图（Base64）+ 想要几条候选 */
data class EnhanceRequest(
  val userRequest: String,
  val previewJpegBase64: String,
  val count: Int,
)

/** 一条候选提示词（解析后的结构，UI 直接用） */
data class PromptCandidate(
  val id: String,
  val title: String,
  val prompt: String,
  val styleTags: List<String>,
  val negativePrompt: String,
  val confidence: Double,
)

/**
 * 调增强模型（OpenAI 兼容 `/chat/completions`），把自然语言需求变成候选提示词。
 *
 * 兼容性都收在两个伴生对象里：
 * - [PromptRequestBuilder]：支持读图的模型带 `image_url`，否则退化成纯文本并明确说明；
 * - [PromptResponseParser]：裸 JSON / ```json 围栏 / 前后夹带解释文字，三层兜底。
 */
class PromptEnhancer(
  private val client: ChatClient = ChatClient(),
) {

  suspend fun enhance(
    req: EnhanceRequest,
    spec: ChatModelSpec,
    apiKey: String,
    baseUrl: String,
    modelId: String,
    extraHeaders: Map<String, String> = emptyMap(),
  ): ApiResult<List<PromptCandidate>> = withContext(Dispatchers.IO) {
    val url = joinUrl(baseUrl, "/chat/completions")
    val body = PromptRequestBuilder.build(req, spec, modelId)
    when (val result = client.postJson(url, apiKey, body, TIMEOUT_SECONDS, extraHeaders)) {
      is ApiResult.Ok -> PromptResponseParser.parseCompletion(result.value)
      is ApiResult.Err -> result
    }
  }

  companion object {
    private const val TIMEOUT_SECONDS = 120L
  }
}

/** 请求体拼装（纯函数，方便单测） */
object PromptRequestBuilder {

  fun build(req: EnhanceRequest, spec: ChatModelSpec, modelId: String): String {
    val system = if (spec.supportsVision) SYSTEM_VISION else SYSTEM_TEXT

    val userContent: String = if (spec.supportsVision) {
      StringBuilder().apply {
        append("[{\"type\":\"text\",\"text\":")
        append(jsonQuote(userPrompt(req)))
        append("},")
        append("{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,")
        append(req.previewJpegBase64.base64Compact())
        append("\",\"detail\":\"")
        append(spec.defaultDetail)
        append("\"}}]")
      }.toString()
    } else {
      jsonQuote(userPrompt(req) + "\n\n（当前无法读取图片，请仅根据用户文字要求推测画面。）")
    }

    return StringBuilder().apply {
      append("{\"model\":")
      append(jsonQuote(modelId))
      append(",\"messages\":[")
      append("{\"role\":\"system\",\"content\":")
      append(jsonQuote(system))
      append("},")
      append("{\"role\":\"user\",\"content\":")
      append(userContent)
      append("}]")
      if (spec.supportsJsonMode) append(",\"response_format\":{\"type\":\"json_object\"}")
      append(",\"stream\":false}")
    }.toString()
  }

  private fun userPrompt(req: EnhanceRequest): String = buildString {
    append("用户要求：")
    append(req.userRequest.trim())
    append("\n请给出 ")
    append(req.count.coerceIn(1, 8))
    append(" 条风格不同的改写方案，必须严格按约定的 JSON 结构返回。")
  }

  private val SYSTEM_VISION = """
    你是资深 AI 绘画提示词工程师。你会同时看到用户的文字要求和一张参考图。
    请结合「画面实际内容」和「用户想改的方向」，产出可直接投喂文生图/图生图模型的提示词。
    要求：
    1. 只输出 JSON，不要任何解释文字；
    2. 结构：{"candidates":[{"title":"简短中文标题","prompt":"完整提示词","style_tags":["标签1","标签2"],"negative_prompt":"不想要的内容","confidence":0.0-1.0}]}
    3. prompt 要具体：主体、动作、构图、光线、色调、材质、镜头感，60-200 字；
    4. 每条风格要有明显差异，不要只是同义替换；
    5. 若用户要求「替换/去掉某个东西」，prompt 里必须先写清楚移除后的画面，再补新元素，避免模型把新东西叠加在原物体上。
  """.trimIndent()

  private val SYSTEM_TEXT = """
    你是资深 AI 绘画提示词工程师。你看不到图片，只能读用户的文字要求。
    请仅根据用户文字要求推测画面，产出可直接投喂文生图/图生图模型的提示词。
    要求：
    1. 只输出 JSON，不要任何解释文字；
    2. 结构：{"candidates":[{"title":"简短中文标题","prompt":"完整提示词","style_tags":["标签1","标签2"],"negative_prompt":"不想要的内容","confidence":0.0-1.0}]}
    3. prompt 要具体：主体、动作、构图、光线、色调、材质、镜头感，60-200 字；
    4. 每条风格要有明显差异。
  """.trimIndent()
}

/** 响应解析：三层兜底，任何畸形输入都返回 Err 而不是抛异常 */
object PromptResponseParser {

  private const val MAX_PROMPT_LENGTH = 800

  fun parseCompletion(body: String): ApiResult<List<PromptCandidate>> {
    val root = MiniJson.parseOrNull(body)?.asObjectMap()
      ?: return ApiResult.Err(0, "模型返回的不是合法 JSON", body.snapshot())

    val errorMessage = root.childObject("error").text("message")
    if (!errorMessage.isNullOrBlank()) {
      return ApiResult.Err(0, errorMessage.trim(), body.snapshot())
    }

    val content = root.array("choices")
      ?.firstOrNull()
      ?.asObjectMap()
      ?.childObject("message")
      ?.text("content")
      ?.takeIf { it.isNotBlank() }
      ?: return ApiResult.Err(0, "模型没有返回内容", body.snapshot())

    return parseCandidates(content)
  }

  fun parseCandidates(content: String): ApiResult<List<PromptCandidate>> {
    val raw = extractJson(content)
      ?: return ApiResult.Err(0, "模型未返回可用提示词", content.snapshot())

    val parsed = MiniJson.parseOrNull(raw)
      ?: return ApiResult.Err(0, "模型未返回可用提示词", content.snapshot())

    val items: List<Any?> = when (parsed) {
      is List<*> -> parsed
      is Map<*, *> -> (parsed as Map<String, Any?>).array("candidates").orEmpty()
      else -> emptyList()
    }

    val result = ArrayList<PromptCandidate>(items.size)
    items.forEachIndexed { index, item ->
      val map = item.asObjectMap()
      val prompt = map.text("prompt", "positive_prompt").orEmpty().trim()
      if (prompt.isEmpty() || prompt.length > MAX_PROMPT_LENGTH) return@forEachIndexed

      val title = map.text("title", "name").orEmpty().trim().ifEmpty { "方案 ${index + 1}" }
      val tags = parseTags(map["style_tags"] ?: map["styleTags"])
      val negative = map.text("negative_prompt", "negativePrompt").orEmpty().trim()
      val confidence = (map.number("confidence", "score") ?: 0.0).coerceIn(0.0, 1.0)

      result += PromptCandidate(
        id = "c" + (result.size + 1),
        title = title,
        prompt = prompt,
        styleTags = tags,
        negativePrompt = negative,
        confidence = confidence,
      )
    }

    return if (result.isEmpty()) {
      ApiResult.Err(0, "模型未返回可用提示词", content.snapshot())
    } else {
      ApiResult.Ok(result)
    }
  }

  private fun parseTags(value: Any?): List<String> = when (value) {
    is List<*> -> value.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
    is String -> value.split('，', ',', '、', ';', '；')
      .map { it.trim() }
      .filter { it.isNotEmpty() }
    else -> emptyList()
  }

  /** 三层兜底：去代码围栏 → 截第一个 { / [ 到最后一个 } / ] */
  private fun extractJson(content: String): String? {
    val text = content.trim()
    if (text.isEmpty()) return null

    val fenced = Regex("```(?:json|JSON)?\\s*([\\s\\S]*?)```")
      .find(text)
      ?.groupValues
      ?.get(1)
      ?.trim()
    if (!fenced.isNullOrEmpty()) {
      return cutBrackets(fenced)
    }

    return cutBrackets(text)
  }

  private fun cutBrackets(text: String): String? {
    val startBrace = text.indexOf('{')
    val startBracket = text.indexOf('[')
    val start = when {
      startBrace < 0 -> startBracket
      startBracket < 0 -> startBrace
      else -> minOf(startBrace, startBracket)
    }
    if (start < 0) return null

    val end = maxOf(text.lastIndexOf('}'), text.lastIndexOf(']'))
    if (end <= start) return null

    return text.substring(start, end + 1)
  }
}
