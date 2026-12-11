package com.doubao.imageapp.data.api

import com.doubao.imageapp.data.model.ChatModelSpec
import com.doubao.imageapp.data.model.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PromptEnhancerParseTest {

  private fun <T> okValue(result: ApiResult<T>): T = when (result) {
    is ApiResult.Ok -> result.value
    is ApiResult.Err -> throw AssertionError("期望 Ok，实际是 Err(${result.httpCode}: ${result.message})")
  }

  private fun errValue(result: ApiResult<*>): ApiResult.Err = when (result) {
    is ApiResult.Err -> result
    is ApiResult.Ok -> throw AssertionError("期望 Err，实际是 Ok(${result.value})")
  }

  private fun completion(content: String): String =
    """{"id":"x","choices":[{"index":0,"message":{"role":"assistant","content":${jsonQuote(content)}}}],"usage":{"total_tokens":10}}"""

  /** 用例 1：正常 JSON（无围栏，标准结构） */
  @Test
  fun `正常JSON解析出三个方案`() {
    val content = """
      {
        "candidates": [
          {"title":"晨雾森林","prompt":"清晨薄雾笼罩的针叶林，丁达尔光束，电影感，超写实，8K","style_tags":["写实","电影感"],"negative_prompt":"模糊，噪点","confidence":0.92},
          {"title":"赛博夜市","prompt":"赛博朋克夜市，霓虹灯牌，雨夜反光地面，广角，高细节","style_tags":["赛博朋克","霓虹"],"confidence":0.86},
          {"title":"水彩小镇","prompt":"水彩风格的地中海小镇，白墙蓝顶，柔和日光，手绘质感","style_tags":["水彩","清新"],"confidence":0.71}
        ]
      }
    """.trimIndent()

    val list = okValue(PromptResponseParser.parseCompletion(completion(content)))
    assertEquals(3, list.size)
    assertEquals("晨雾森林", list[0].title)
    assertEquals(listOf("写实", "电影感"), list[0].styleTags)
    assertEquals("模糊，噪点", list[0].negativePrompt)
    assertEquals(0.92, list[0].confidence, 1e-9)
    assertEquals("c1", list[0].id)
    assertEquals("c3", list[2].id)
    assertEquals("", list[1].negativePrompt)
  }

  /** 用例 2：带 ```json 围栏 */
  @Test
  fun `代码围栏json也能解析`() {
    val content = "```json\n" + """
      {"candidates":[{"title":"A","prompt":"一只橘猫坐在窗台，午后阳光，暖色调，浅景深","style_tags":["生活"]}]}
    """.trimIndent() + "\n```"

    val list = okValue(PromptResponseParser.parseCandidates(content))
    assertEquals(1, list.size)
    assertEquals("A", list[0].title)
    assertEquals("一只橘猫坐在窗台，午后阳光，暖色调，浅景深", list[0].prompt)
  }

  /** 用例 3：前后有解释文字（无围栏，靠第一个 { 到最后一个 } 截取） */
  @Test
  fun `前后有解释文字也能解析`() {
    val content = "好的，以下是 3 个不同风格的方案，请查收：\n" + """
      {"candidates":[{"title":"方案A","prompt":"雪山日出，长曝光，冷暖对比，超广角"},{"title":"方案B","prompt":"沙漠驼队剪影，金色沙丘，极简构图"}]}
    """.trimIndent() + "\n如果还需要更多风格，可以告诉我。"

    val list = okValue(PromptResponseParser.parseCandidates(content))
    assertEquals(2, list.size)
    assertEquals("雪山日出，长曝光，冷暖对比，超广角", list[0].prompt)
    assertEquals("方案B", list[1].title)
  }

  /** 用例 4：字段缺失容错（title / style_tags / confidence / negative_prompt 都没有） */
  @Test
  fun `字段缺失按默认值兜底`() {
    val content =
      """{"candidates":[{"prompt":"一只柴犬在草地上奔跑，逆光，暖色，浅景深"},{"prompt":"夜景城市天际线，长曝光车轨"}]}"""

    val list = okValue(PromptResponseParser.parseCandidates(content))
    assertEquals(2, list.size)
    assertEquals("方案 1", list[0].title)
    assertEquals("方案 2", list[1].title)
    assertTrue(list[0].styleTags.isEmpty())
    assertEquals("", list[0].negativePrompt)
    assertEquals(0.0, list[0].confidence, 1e-9)
  }

  /** 用例 5：空数组 → Err(0, "模型未返回可用提示词") */
  @Test
  fun `空数组返回错误`() {
    val err = errValue(PromptResponseParser.parseCandidates("""{"candidates":[]}"""))
    assertEquals(0, err.httpCode)
    assertEquals("模型未返回可用提示词", err.message)

    // 全是空 prompt 也算空
    val blank = PromptResponseParser.parseCandidates("""{"candidates":[{"prompt":""},{"prompt":"   "}]}""")
    errValue(blank)
  }

  /** 补充：单条 prompt 为空或超过 800 字被丢弃，其余保留 */
  @Test
  fun `空或超长prompt被丢弃`() {
    val longPrompt = "长".repeat(801)
    val content = """{"candidates":[
      {"title":"保留","prompt":"正常长度的一条提示词，主体明确，光线自然"},
      {"title":"空","prompt":"   "},
      {"title":"超长","prompt":"$longPrompt"},
      {"title":"边界","prompt":"${"边".repeat(800)}"}
    ]}"""

    val list = okValue(PromptResponseParser.parseCandidates(content))
    assertEquals(2, list.size)
    assertEquals("保留", list[0].title)
    assertEquals("边界", list[1].title)
    assertEquals(800, list[1].prompt.length)
  }

  /** 补充：裸数组、字段别名、confidence 越界被夹住 */
  @Test
  fun `裸数组与字段别名兼容`() {
    val content = """[{"name":"夜景","positive_prompt":"城市夜景，霓虹，雨","styleTags":"赛博朋克，霓虹","score":1.4}]"""
    val list = okValue(PromptResponseParser.parseCandidates(content))
    assertEquals(1, list.size)
    assertEquals("夜景", list[0].title)
    assertEquals(listOf("赛博朋克", "霓虹"), list[0].styleTags)
    assertEquals(1.0, list[0].confidence, 1e-9)
  }

  @Test
  fun `响应层错误与缺content`() {
    val errorBody = """{"error":{"code":"InvalidApiKey","message":"the api key is invalid"}}"""
    assertEquals("the api key is invalid", errValue(PromptResponseParser.parseCompletion(errorBody)).message)

    val noContent = """{"choices":[{"message":{"role":"assistant"}}]}"""
    errValue(PromptResponseParser.parseCompletion(noContent))

    errValue(PromptResponseParser.parseCompletion("oops"))
  }

  /** 请求体：视觉模型带 image_url + detail；不支持读图的模型退化为纯文本且明确说明 */
  @Test
  fun `请求体拼装正确`() {
    val visionSpec = ModelCatalog.chatModel("deepseek-flash")!!
    val body = PromptRequestBuilder.build(
      EnhanceRequest(userRequest = "赛博朋克风 \"夜景\"", previewJpegBase64 = "QUJD", count = 2),
      visionSpec,
      visionSpec.id,
    )
    val root = MiniJson.parseOrNull(body).asObjectMap()
    assertEquals(visionSpec.id, root.text("model"))
    assertEquals("json_object", root.childObject("response_format").text("type"))

    val messages = root.array("messages")!!
    assertEquals(2, messages.size)
    val userContent = messages[1].asObjectMap()["content"]
    assertTrue(userContent is List<*>)
    val parts = userContent as List<*>
    assertEquals(2, parts.size)
    assertEquals("text", parts[0].asObjectMap().text("type"))
    val imageUrl = parts[1].asObjectMap().childObject("image_url")
    assertTrue(imageUrl.text("url")!!.startsWith("data:image/jpeg;base64,QUJD"))
    assertEquals("high", imageUrl.text("detail"))

    // 不支持读图的模型：不塞 image_url，只用文字，并说明"仅根据文字推测"
    // 纯文本模型：目录里已不再内置，这里直接构造（测的是退化逻辑，不是目录内容）
    val textSpec = ChatModelSpec(
      id = "deepseek-v4-pro",
      label = "纯文本模型",
      baseUrl = "https://api.deepseek.com",
      supportsVision = false,
      supportsJsonMode = true,
      defaultDetail = "auto",
      maxImageSide = 0,
    )
    assertTrue(!textSpec.supportsVision)
    val textBody = PromptRequestBuilder.build(
      EnhanceRequest(userRequest = "极简白底", previewJpegBase64 = "QUJD", count = 3),
      textSpec,
      textSpec.id,
    )
    val textRoot = MiniJson.parseOrNull(textBody).asObjectMap()
    val textContent = textRoot.array("messages")!![1].asObjectMap()["content"]
    assertTrue("不支持读图时 content 必须是纯字符串", textContent is String)
    assertTrue((textContent as String).contains("极简白底"))
    assertTrue("应说明无法读图", textContent.contains("当前无法读取图片"))
    assertFalse("不应带 image_url", textBody.contains("data:image/jpeg;base64"))
    assertFalse("不应带 image_url 类型", textBody.contains("image_url"))
    val systemPrompt = textRoot.array("messages")!![0].asObjectMap().text("content")!!
    assertTrue("system prompt 应要求仅按文字推测", systemPrompt.contains("仅根据用户文字要求推测画面"))
    // JSON Output 依旧开启
    assertEquals("json_object", textRoot.childObject("response_format").text("type"))
  }

  /** 三层兜底在畸形输入下不能崩 */
  @Test
  fun `畸形输入不崩溃`() {
    for (text in listOf("", "   ", "```json\n```", "{", "}", "[]", "{}", "```\nnope\n```")) {
      val result = PromptResponseParser.parseCandidates(text)
      if (result is ApiResult.Ok) {
        fail("不应从 \"$text\" 解析出候选")
      }
    }
  }
}
