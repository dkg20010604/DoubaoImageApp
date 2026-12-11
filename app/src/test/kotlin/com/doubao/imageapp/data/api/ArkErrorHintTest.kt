package com.doubao.imageapp.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 方舟报错提示：真人隐私与版权审核必须拆成两条独立提示 */
class ArkErrorHintTest {

  private val copyrightMessage =
    "The request failed because the output image may be related to copyright restrictions. " +
      "Request id: 021796825625667b648e9cf9b6a9b44c934b (HTTP 400)"

  private val realPersonMessage =
    "InputImageSensitiveContentDetected.PrivacyInformation: " +
      "The input image may contain real person, please replace it and try again. (HTTP 400)"

  @Test
  fun `真机实测版权报错归类为版权审核`() {
    assertEquals(ArkErrorKind.COPYRIGHT_POLICY, ArkErrorHint.classify(copyrightMessage))
    val hint = ArkErrorHint.hint(copyrightMessage)
    assertTrue(hint.contains("版权"))
    assertTrue(hint.contains("改小尺寸没用"))
    assertTrue(hint.contains("原样重试一次"))
    assertTrue(hint.contains("Request ID"))
  }

  @Test
  fun `真人隐私报错单独归类 且明确改提示词无效`() {
    assertEquals(ArkErrorKind.REAL_PERSON_PRIVACY, ArkErrorHint.classify(realPersonMessage))
    val hint = ArkErrorHint.hint(realPersonMessage)
    assertTrue(hint.contains("真人"))
    assertTrue("必须明确改提示词无效", hint.contains("改提示词") && hint.contains("无效"))
    assertTrue("必须说明只能换输入图", hint.contains("只能换输入图"))
    assertTrue(hint.contains("不是") && hint.contains("不支持真人改图"))
  }

  @Test
  fun `两条提示互不相同 且版权提示不再把真人肖像当触发项`() {
    val privacy = ArkErrorHint.hintFor(ArkErrorKind.REAL_PERSON_PRIVACY)
    val policy = ArkErrorHint.hintFor(ArkErrorKind.COPYRIGHT_POLICY)
    assertFalse("两类提示必须分开", privacy == policy)
    assertFalse("版权提示不应再列真人肖像为触发元素", policy.contains("真人肖像"))
    assertFalse("隐私提示不应指导用户精简提示词", privacy.contains("精简提示词"))
    assertTrue(privacy.startsWith("\n\n"))
    assertTrue(policy.startsWith("\n\n"))
  }

  @Test
  fun `同时含真人与敏感词时优先判为真人隐私`() {
    val mixed = "InputImageSensitiveContentDetected: may contain real person, sensitive content detected"
    assertEquals(ArkErrorKind.REAL_PERSON_PRIVACY, ArkErrorHint.classify(mixed))
  }

  @Test
  fun `中文官方文案也能命中对应分支`() {
    assertEquals(
      ArkErrorKind.REAL_PERSON_PRIVACY,
      ArkErrorHint.classify("输入图片可能包含真人，请您更换后重试"),
    )
    assertEquals(
      ArkErrorKind.COPYRIGHT_POLICY,
      ArkErrorHint.classify("生成的图片可能涉及版权限制，请您更换输入内容后重试"),
    )
    assertEquals(
      ArkErrorKind.COPYRIGHT_POLICY,
      ArkErrorHint.classify("PolicyViolation"),
    )
  }

  @Test
  fun `大小写不敏感`() {
    assertEquals(
      ArkErrorKind.COPYRIGHT_POLICY,
      ArkErrorHint.classify("COPYRIGHT RESTRICTIONS"),
    )
    assertEquals(
      ArkErrorKind.REAL_PERSON_PRIVACY,
      ArkErrorHint.classify("PRIVACYINFORMATION: REAL PERSON"),
    )
  }

  @Test
  fun `其它分支保持原有行为`() {
    assertEquals(
      ArkErrorKind.MODEL_UNAVAILABLE,
      ArkErrorHint.classify("The model doubao-seedream-4-5-251128 does not exist or you do not have access to it"),
    )
    assertEquals(ArkErrorKind.SAFE_EXPERIENCE_QUOTA, ArkErrorHint.classify("usage limit exceeded"))
    assertEquals(ArkErrorKind.SAFE_EXPERIENCE_QUOTA, ArkErrorHint.classify("has been paused"))
    assertEquals(ArkErrorKind.INVALID_KEY, ArkErrorHint.classify("Invalid API Key"))
    assertEquals(ArkErrorKind.OTHER, ArkErrorHint.classify("network timeout"))
    assertEquals("", ArkErrorHint.hint("network timeout"))
    assertTrue(ArkErrorHint.hintFor(ArkErrorKind.MODEL_UNAVAILABLE).contains("下线"))
  }
}
