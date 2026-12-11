package com.doubao.imageapp.data.api

import com.doubao.imageapp.data.model.ModelCatalog
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 千问生图：严格按官方文档校验（2026-12）
 * - 同步接口 `/api/v1/services/aigc/multimodal-generation/generation`
 * - 请求体 input.messages[].content[] + parameters{}
 * - size 用 `宽*高`
 */
class QwenImageClientTest {

  private fun <T> okValue(result: ApiResult<T>): T = when (result) {
    is ApiResult.Ok -> result.value
    is ApiResult.Err -> throw AssertionError("期望 Ok，实际是 Err(${result.httpCode}: ${result.message})")
  }

  private fun errValue(result: ApiResult<*>): ApiResult.Err = when (result) {
    is ApiResult.Err -> result
    is ApiResult.Ok -> throw AssertionError("期望 Err，实际是 Ok(${result.value})")
  }

  private val syncJson =
    """{"output":{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":[{"image":"https://dashscope-result.oss-cn-beijing.aliyuncs.com/a.png"}]}}]},"usage":{"width":2048,"height":2048,"image_count":1},"request_id":"r1"}"""

  @Test
  fun `走官方同步路径并解析同步响应`() = runBlocking {
    val transport = RecordingTransport(syncJson)
    val spec = ModelCatalog.imageModel("qwen-image-3.0")!!
    val image = okValue(
      QwenImageClient(transport.client()).generate(
        ImageGenRequest(spec.id, "一只橘猫", emptyList(), "2048x2048"),
        "sk-qwen",
        "https://dashscope.aliyuncs.com",
      ),
    )

    assertEquals("https://dashscope-result.oss-cn-beijing.aliyuncs.com/a.png", image.url)
    assertNull(image.b64Json)
    assertEquals("2048x2048", image.actualSize)
    assertEquals(
      "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation",
      transport.lastUrl,
    )
    assertEquals("Bearer sk-qwen", transport.lastAuth)
  }

  @Test
  fun `请求体是多模态对话结构且size用星号`() = runBlocking {
    val transport = RecordingTransport(syncJson)
    val spec = ModelCatalog.imageModel("qwen-image-3.0")!!
    QwenImageClient(transport.client()).generate(
      ImageGenRequest(
        modelId = spec.id,
        prompt = "赛博朋克夜市",
        referenceJpegBase64 = emptyList(),
        size = "2368x1728",
        watermark = false,
        negativePrompt = "模糊, 低清",
      ),
      "k",
      "https://dashscope.aliyuncs.com",
    )

    val root = MiniJson.parseOrNull(transport.lastBody!!).asObjectMap()
    assertEquals("qwen-image-3.0", root.text("model"))

    val messages = root.childObject("input").array("messages")!!
    assertEquals("只支持单轮", 1, messages.size)
    val content = messages[0].asObjectMap().array("content")!!
    assertEquals("角色必须是 user", "user", messages[0].asObjectMap().text("role"))
    assertEquals("赛博朋克夜市", content[0].asObjectMap().text("text"))

    val params = root.childObject("parameters")
    assertEquals("官方要求 宽*高（星号）", "2368*1728", params.text("size"))
    assertEquals(1.0, params.number("n")!!, 1e-9)
    assertEquals("prompt_extend 默认 true，必须关", false, params.bool("prompt_extend")!!)
    assertEquals(false, params.bool("watermark")!!)
    assertEquals("模糊, 低清", params.text("negative_prompt"))
  }

  @Test
  fun `图生图把参考图放进 content 且排在文字前`() = runBlocking {
    val transport = RecordingTransport(syncJson)
    val spec = ModelCatalog.imageModel("qwen-image-3.0-pro")!!
    val one = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
    QwenImageClient(transport.client()).generate(
      ImageGenRequest(spec.id, "改成水彩风格", listOf(one), "1024x1024"),
      "k",
      "https://dashscope.aliyuncs.com",
    )

    val root = MiniJson.parseOrNull(transport.lastBody!!).asObjectMap()
    val content = root.childObject("input").array("messages")!![0].asObjectMap().array("content")!!
    assertEquals(2, content.size)
    assertEquals(
      "data:image/jpeg;base64,AQIDBA==",
      content[0].asObjectMap().text("image"),
    )
    assertEquals("改成水彩风格", content[1].asObjectMap().text("text"))
    assertEquals("1024*1024", root.childObject("parameters").text("size"))
  }

  @Test
  fun `多参考图拼出合法JSON且每张都是独立image对象`() = runBlocking {
    val transport = RecordingTransport(syncJson)
    val spec = ModelCatalog.imageModel("qwen-image-2.1-turbo")!!
    val enc = { b: Byte -> java.util.Base64.getEncoder().encodeToString(byteArrayOf(b)) }
    QwenImageClient(transport.client()).generate(
      ImageGenRequest(
        modelId = spec.id,
        prompt = "把图1的衣服换成图2的",
        referenceJpegBase64 = listOf(enc(1), enc(2), enc(3)),
        size = "1024x1024",
      ),
      "k",
      "https://dashscope.aliyuncs.com",
    )

    // 关键回归：修复前这里 MiniJson.parseOrNull 返回 null（分隔符误抄 Ark 的数组写法）
    val body = transport.lastBody!!
    val root = requireNotNull(MiniJson.parseOrNull(body).asObjectMap().takeIf { it.isNotEmpty() }) {
      "多图请求体必须是合法 JSON，实际：$body"
    }
    val content = root.childObject("input").array("messages")!![0].asObjectMap().array("content")!!
    assertEquals("3 张图 + 1 段文字 = 4 个 content 项", 4, content.size)
    assertEquals("data:image/jpeg;base64,AQ==", content[0].asObjectMap().text("image"))
    assertEquals("data:image/jpeg;base64,Ag==", content[1].asObjectMap().text("image"))
    assertEquals("data:image/jpeg;base64,Aw==", content[2].asObjectMap().text("image"))
    assertEquals("把图1的衣服换成图2的", content[3].asObjectMap().text("text"))
    assertTrue("text 必须是最后一个对象", content.last().asObjectMap().containsKey("text"))
  }

  @Test
  fun `2点1系列不发送negative_prompt`() = runBlocking {
    val transport = RecordingTransport(syncJson)
    val spec = ModelCatalog.imageModel("qwen-image-2.1-turbo")!!
    QwenImageClient(transport.client()).generate(
      ImageGenRequest(spec.id, "一只猫", emptyList(), "1024x1024", negativePrompt = "模糊"),
      "k",
      "https://dashscope.aliyuncs.com",
    )
    val params = MiniJson.parseOrNull(transport.lastBody!!).asObjectMap().childObject("parameters")
    assertNull("2.1 不支持负向词，不能发送", params.text("negative_prompt"))
    assertEquals(false, params.bool("enable_thinking")!!)
  }

  @Test
  fun `原生错误结构能取到 message`() = runBlocking {
    val transport = RecordingTransport(
      """{"code":"InvalidApiKey","message":"Invalid API-key provided.","request_id":"x"}""",
      code = 401,
    )
    val spec = ModelCatalog.imageModel("qwen-image-3.0")!!
    val err = errValue(
      QwenImageClient(transport.client()).generate(
        ImageGenRequest(spec.id, "x", emptyList(), "1024x1024"),
        "bad-key",
        "https://dashscope.aliyuncs.com",
      ),
    )
    assertEquals(401, err.httpCode)
    assertTrue(err.message.contains("Invalid API-key provided."))
  }

  @Test
  fun `异步任务结构也能解析`() = runBlocking {
    val transport = RecordingTransport(
      """{"output":{"task_status":"SUCCEEDED","results":[{"url":"https://x/1.png"}]}}""",
    )
    val spec = ModelCatalog.imageModel("qwen-image-3.0")!!
    val image = okValue(
      QwenImageClient(transport.client()).generate(
        ImageGenRequest(spec.id, "x", emptyList(), "1024x1024"),
        "k",
        "https://dashscope.aliyuncs.com",
      ),
    )
    assertEquals("https://x/1.png", image.url)
  }

  @Test
  fun `baseUrl 为空回落到默认域名`() = runBlocking {
    val transport = RecordingTransport(syncJson)
    val spec = ModelCatalog.imageModel("qwen-image-3.0")!!
    QwenImageClient(transport.client()).generate(
      ImageGenRequest(spec.id, "x", emptyList(), "1024x1024"),
      "k",
      "",
    )
    assertTrue(transport.lastUrl!!.startsWith("https://dashscope.aliyuncs.com/api/v1/services/"))
  }
}

class ImageGenRouterTest {

  private fun <T> okValue(result: ApiResult<T>): T = when (result) {
    is ApiResult.Ok -> result.value
    is ApiResult.Err -> throw AssertionError("期望 Ok，实际是 Err(${result.httpCode}: ${result.message})")
  }

  private fun router(transport: RecordingTransport): ImageGenRouter = ImageGenRouter(
    ark = ArkImageClient(transport.client()),
    qwen = QwenImageClient(transport.client()),
  )

  private val qwenJson =
    """{"output":{"choices":[{"message":{"role":"assistant","content":[{"image":"https://q/1.png"}]}}]},"usage":{"width":2288,"height":1824}}"""
  private val arkJson = """{"data":[{"url":"https://a/1.png","size":"3200x2560"}]}"""

  @Test
  fun `QWEN spec 走百炼并夹尺寸`() = runBlocking {
    val transport = RecordingTransport(qwenJson)
    val spec = ModelCatalog.imageModel("qwen-image-3.0")!!
    val image = okValue(
      router(transport).generate(
        spec = spec,
        req = ImageGenRequest(spec.id, "一只猫", emptyList(), "3200x2560"),
        apiKey = "sk-qwen",
        baseUrl = "https://dashscope.aliyuncs.com",
      ),
    )

    assertEquals("https://q/1.png", image.url)
    assertTrue(
      "应走官方同步路径：${transport.lastUrl}",
      transport.lastUrl!!.endsWith("/api/v1/services/aigc/multimodal-generation/generation"),
    )
    val body = MiniJson.parseOrNull(transport.lastBody!!).asObjectMap()
    val size = body.childObject("parameters").text("size")!!
    assertTrue("Qwen 用星号：$size", size.contains("*"))
    val (w, h) = size.split("*").map { it.toInt() }
    assertTrue("8MP 应被夹到 <= ${spec.maxPixels}，实际 $size", w.toLong() * h.toLong() <= spec.maxPixels)
    assertTrue(w.toLong() * h.toLong() >= spec.minPixels)
    assertEquals("宽应 16 对齐：$size", 0, w % 16)
    assertEquals("高应 16 对齐：$size", 0, h % 16)
    assertEquals(2288 to 1824, w to h)
    assertEquals(false, body.childObject("parameters").bool("prompt_extend")!!)
  }

  @Test
  fun `ARK spec 走方舟并保持尺寸`() = runBlocking {
    val transport = RecordingTransport(arkJson)
    val spec = ModelCatalog.imageModel("doubao-seedream-4-0-260415")!!
    val image = okValue(
      router(transport).generate(
        spec = spec,
        req = ImageGenRequest(spec.id, "一只狗", emptyList(), "3200x2560", responseFormat = "url"),
        apiKey = "ark-key",
        baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
      ),
    )

    assertEquals("https://a/1.png", image.url)
    assertEquals("3200x2560", image.actualSize)
    assertEquals(
      "https://ark.cn-beijing.volces.com/api/v3/images/generations",
      transport.lastUrl,
    )
    val body = MiniJson.parseOrNull(transport.lastBody!!).asObjectMap()
    assertEquals("3200x2560", body.text("size"))
    assertEquals("Ark 侧默认 true，必须显式关掉", false, body.bool("watermark")!!)
    assertNull("Ark 请求体不应有 prompt_extend", body["prompt_extend"])
    assertNull("Ark 没有负向提示词字段", body["negative_prompt"])
  }

  @Test
  fun `档位字符串被展开`() = runBlocking {
    val qwenTransport = RecordingTransport(qwenJson)
    val qwenSpec = ModelCatalog.imageModel("qwen-image-3.0")!!
    router(qwenTransport).generate(qwenSpec, ImageGenRequest(qwenSpec.id, "x", emptyList(), "2K"), "k", "")
    assertEquals(
      "2048*2048",
      MiniJson.parseOrNull(qwenTransport.lastBody!!).asObjectMap().childObject("parameters").text("size"),
    )
    assertTrue(qwenTransport.lastUrl!!.startsWith("https://dashscope.aliyuncs.com"))

    val arkTransport = RecordingTransport(arkJson)
    val arkSpec = ModelCatalog.imageModel("doubao-seedream-4-0-260415")!!
    router(arkTransport).generate(arkSpec, ImageGenRequest(arkSpec.id, "x", emptyList(), "2K"), "k", "")
    assertEquals(
      "2048x2048",
      MiniJson.parseOrNull(arkTransport.lastBody!!).asObjectMap().text("size"),
    )
    assertTrue(arkTransport.lastUrl!!.startsWith("https://ark.cn-beijing.volces.com/api/v3"))
  }

  @Test
  fun `size解析`() {
    assertEquals(1024 to 768, ImageSizeParser.parse("1024x768"))
    assertEquals(2048 to 2048, ImageSizeParser.parse("2048X2048"))
    assertEquals(2048 to 1152, ImageSizeParser.parse("2048×1152"))
    assertEquals(1328 to 1328, ImageSizeParser.parse("1328*1328"))
    assertEquals(2048 to 2048, ImageSizeParser.parse("2K"))
    assertEquals(4096 to 4096, ImageSizeParser.parse(" 4K "))
    assertNull(ImageSizeParser.parse(""))
    assertNull(ImageSizeParser.parse("huge"))
    assertNull(ImageSizeParser.parse("1x1"))
  }
}

/** 假传输层：拦截请求、记录 URL/Body/鉴权头，返回固定 JSON —— 单测不联网 */
private class RecordingTransport(
  private val responseJson: String,
  private val code: Int = 200,
) {
  var lastUrl: String? = null
  var lastBody: String? = null
  var lastAuth: String? = null

  fun client(): ChatClient {
    val interceptor = Interceptor { chain ->
      val request = chain.request()
      lastUrl = request.url.toString()
      lastAuth = request.header("Authorization")
      val buffer = Buffer()
      request.body?.writeTo(buffer)
      lastBody = buffer.readUtf8()
      Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("OK")
        .body(responseJson.toResponseBody("application/json".toMediaType()))
        .build()
    }
    return ChatClient(OkHttpClient.Builder().addInterceptor(interceptor).build())
  }
}
