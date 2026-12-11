package com.doubao.imageapp.data.api

import java.util.Base64
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ArkImageClientParseTest {

  private fun <T> okValue(result: ApiResult<T>): T = when (result) {
    is ApiResult.Ok -> result.value
    is ApiResult.Err -> throw AssertionError("期望 Ok，实际是 Err(${result.httpCode}: ${result.message})")
  }

  private fun errValue(result: ApiResult<*>): ApiResult.Err = when (result) {
    is ApiResult.Err -> result
    is ApiResult.Ok -> throw AssertionError("期望 Err，实际是 Ok(${result.value})")
  }

  /** 用例 1：url 版 */
  @Test
  fun `url版生图响应`() {
    val raw = """{"model":"doubao-seedream-4-0-250828","created":1730000000,
      "data":[{"url":"https://ark.example.com/gen/abc.png","size":"2048x2048"}],
      "usage":{"generated_images":1,"output_tokens":4096,"total_tokens":4096}}"""

    val image = okValue(ImageResponseParser.parse(raw))
    assertEquals("https://ark.example.com/gen/abc.png", image.url)
    assertNull(image.b64Json)
    assertEquals("2048x2048", image.actualSize)
  }

  /** 用例 2：b64 版 */
  @Test
  fun `b64版生图响应`() {
    val raw = """{"created":1730000000,"data":[{"b64_json":"iVBORw0KGgoAAAANSUhEUg==","size":"1024x1024"}]}"""

    val image = okValue(ImageResponseParser.parse(raw))
    assertNull(image.url)
    assertEquals("iVBORw0KGgoAAAANSUhEUg==", image.b64Json)
    assertEquals("1024x1024", image.actualSize)
  }

  /** 用例 3：错误版（error 对象 / 顶层 code+message / data[0].error 都要认） */
  @Test
  fun `错误版生图响应`() {
    val arkError = """{"error":{"code":"InputImageSensitiveContentDetected","message":"input image is sensitive"}}"""
    assertEquals("input image is sensitive", errValue(ImageResponseParser.parse(arkError)).message)

    val topLevel = """{"code":400,"message":"missing required parameter: prompt"}"""
    val topErr = errValue(ImageResponseParser.parse(topLevel))
    assertEquals(400, topErr.httpCode)
    assertEquals("missing required parameter: prompt", topErr.message)

    val dataError = """{"data":[{"error":{"code":"InternalServiceError","message":"generation failed"}}]}"""
    assertEquals("generation failed", errValue(ImageResponseParser.parse(dataError)).message)

    // 既没有 url 也没有 b64
    errValue(ImageResponseParser.parse("""{"data":[{"size":"1024x1024"}]}"""))

    errValue(ImageResponseParser.parse("not json"))
  }

  /** 请求体：无参考图 / 有参考图的前后缀拼接后，必须是合法 JSON 且结构正确 */
  @Test
  fun `请求体结构正确`() {
    val plain = ArkImageRequest.buildBody(
      ImageGenRequest(
        modelId = "doubao-seedream-4-0-250828",
        prompt = "一只猫，超写实\n8K",
        referenceJpegBase64 = emptyList(),
        size = "2K",
        responseFormat = "url",
        watermark = false,
      ),
    )
    val root = MiniJson.parseOrNull(plain).asObjectMap()
    assertEquals("doubao-seedream-4-0-250828", root.text("model"))
    assertEquals("一只猫，超写实\n8K", root.text("prompt"))
    assertEquals("2K", root.text("size"))
    assertEquals("url", root.text("response_format"))
    assertEquals(false, root.bool("watermark")!!)
    assertNull(root["image"])

    val req = ImageGenRequest(
      modelId = "doubao-seedream-4-0-250828",
      prompt = "参考图改风格",
      referenceJpegBase64 = emptyList(),
      size = "2048x2048",
      responseFormat = "b64_json",
      watermark = true,
    )
    val single = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
    val joined = ArkImageRequest.bodyPrefixWithImage(req) + single + ArkImageRequest.BODY_SUFFIX_WITH_IMAGE
    val joinedRoot = MiniJson.parseOrNull(joined).asObjectMap()
    val images = joinedRoot.array("image")!!
    assertEquals(1, images.size)
    assertEquals("data:image/jpeg;base64,$single", images[0])
    assertEquals(true, joinedRoot.bool("watermark")!!)

    // 多图：分隔符把两段 base64 连接成数组
    val two = ArkImageRequest.bodyPrefixWithImage(req) +
      Base64.getEncoder().encodeToString(byteArrayOf(9)) +
      ArkImageRequest.IMAGE_SEPARATOR +
      Base64.getEncoder().encodeToString(byteArrayOf(8, 7)) +
      ArkImageRequest.BODY_SUFFIX_WITH_IMAGE
    assertEquals(2, MiniJson.parseOrNull(two).asObjectMap().array("image")!!.size)
  }

  /** 默认请求绝不能带 background / output_format（真机 5.0 Pro/Flash 400 的根因） */
  @Test
  fun `默认不带透明背景参数`() {
    val body = ArkImageRequest.buildBody(
      ImageGenRequest(
        modelId = "doubao-seedream-5-0-pro-260628",
        prompt = "改风格",
        referenceJpegBase64 = emptyList(),
        size = "2048x2048",
      ),
    )
    val root = MiniJson.parseOrNull(body).asObjectMap()
    assertNull("默认不能发 background", root["background"])
    assertNull("默认不能发 output_format", root["output_format"])
  }

  /** 透明模式：PNG data URL + background=transparent + output_format=png 三者必须同时到位 */
  @Test
  fun `透明模式发PNG参考图与transparent参数`() {
    val req = ImageGenRequest(
      modelId = "doubao-seedream-5-0-pro-260628",
      prompt = "抠图",
      referenceJpegBase64 = emptyList(),
      size = "2048x2048",
      background = "transparent",
      outputFormat = "png",
      referenceMime = "image/png",
    )
    val single = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
    val joined = ArkImageRequest.bodyPrefixWithImage(req) + single + ArkImageRequest.BODY_SUFFIX_WITH_IMAGE
    val root = MiniJson.parseOrNull(joined).asObjectMap()
    val pngImages = root.array("image")!!
    assertEquals(1, pngImages.size)
    assertEquals("data:image/png;base64,$single", pngImages[0])
    assertEquals("transparent", root.text("background"))
    assertEquals("png", root.text("output_format"))

    // 多图分隔符也必须跟着 mime 走
    assertEquals(
      "\",\"data:image/png;base64,",
      ArkImageRequest.dataUrlSeparator("image/png"),
    )
    assertEquals(
      "\",\"data:image/jpeg;base64,",
      ArkImageRequest.dataUrlSeparator("image/jpeg"),
    )
  }
}

class ChatClientBodyTest {

  /** 流式 base64：分块连续编码必须与一次性编码完全一致 */
  @Test
  fun `分块base64与整体编码一致`() {
    val raw = ByteArray(5000) { (it % 251).toByte() }
    // 故意用不是 3 的倍数的块大小，验证跨块分组
    val chunks = raw.chunked(1000)
    assertTrue(chunks.size > 1)

    val buffer = Buffer()
    Base64Stream.write(buffer.outputStream(), chunks)
    val actual = buffer.readUtf8()
    assertEquals(Base64.getEncoder().encodeToString(raw), actual)
    assertEquals(4 * ((raw.size + 2) / 3), actual.length)

    // 1 字节边界（要补两个 '='）
    val small = Buffer()
    Base64Stream.write(small.outputStream(), listOf(byteArrayOf(7)))
    assertEquals(Base64.getEncoder().encodeToString(byteArrayOf(7)), small.readUtf8())

    // 空内容
    val empty = Buffer()
    Base64Stream.write(empty.outputStream(), emptyList())
    assertEquals("", empty.readUtf8())
  }

  /** JsonBody 的 Content-Length 必须与实际写入字节数一致，且拼出来的 JSON 可解析 */
  @Test
  fun `流式请求体长度与内容正确`() {
    val imageBytes = ByteArray(4096) { (it * 7 % 256).toByte() }
    val parts = listOf(
      JsonPart.Text("""{"model":"m","image":["data:image/jpeg;base64,"""),
      JsonPart.Base64(imageBytes.chunked(1093)),
      JsonPart.Text(""""],"size":"2K"}"""),
    )
    val body = JsonBody(parts)

    val buffer = Buffer()
    body.writeTo(buffer)
    val written = buffer.readByteArray()
    // Content-Length 必须与真实写入字节严格一致，否则请求体会被截断
    assertEquals(written.size.toLong(), body.contentLength())
    assertEquals("application/json; charset=utf-8", body.contentType().toString())

    val root = MiniJson.parseOrNull(String(written, Charsets.UTF_8)).asObjectMap()
    assertEquals("m", root.text("model"))
    assertEquals(
      "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(imageBytes),
      root.array("image")!![0],
    )
  }

  /** 多个独立 base64 片段（多图）必须各自补 padding，仍能被解析 */
  @Test
  fun `多个独立base64片段`() {
    val first = byteArrayOf(1, 2, 3)
    val second = byteArrayOf(4, 5)
    val parts = listOf(
      JsonPart.Text("{\"image\":[\""),
      JsonPart.Base64(listOf(first)),
      JsonPart.Text("\",\""),
      JsonPart.Base64(listOf(second)),
      JsonPart.Text("\"]}"),
    )
    val body = JsonBody(parts)
    val buffer = Buffer()
    body.writeTo(buffer)
    val json = buffer.readUtf8()
    assertEquals(json.toByteArray(Charsets.UTF_8).size.toLong(), body.contentLength())
    val images = MiniJson.parseOrNull(json).asObjectMap().array("image")!!
    assertEquals(Base64.getEncoder().encodeToString(first), images[0])
    assertEquals(Base64.getEncoder().encodeToString(second), images[1])
  }

  @Test
  fun `URL拼接与错误信息`() {
    assertEquals(
      "https://ark.cn-beijing.volces.com/api/v3/images/generations",
      joinUrl("https://ark.cn-beijing.volces.com/api/v3/", "/images/generations"),
    )
    assertEquals(
      "https://api.deepseek.com/chat/completions",
      joinUrl("https://api.deepseek.com", "chat/completions"),
    )

    val message = ChatClient.errorMessage(401, """{"error":{"message":"the api key is invalid"}}""")
    assertTrue(message.contains("the api key is invalid"))
    assertTrue(message.contains("401"))
    assertTrue(ChatClient.errorMessage(429, "").contains("429"))
  }

  /** 网络消息映射覆盖常见异常 */
  @Test
  fun `网络异常映射为中文提示且不含内部细节`() {
    val cases = listOf(
      java.net.UnknownHostException("ark.cn-beijing.volces.com") to "域名",
      java.net.SocketTimeoutException("timeout") to "超时",
    )
    for ((error, keyword) in cases) {
      val message = ChatClient.networkMessage(error)
      assertTrue("$message 应包含 $keyword", message.contains(keyword))
    }
  }
}
