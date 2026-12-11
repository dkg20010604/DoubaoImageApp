package com.doubao.imageapp.data.api

/**
 * 火山方舟生图报错的可操作提示（纯逻辑，不依赖 Android，便于单测）。
 *
 * 关键区分（官方《错误码》文档）：
 * - `InputImageSensitiveContentDetected.PrivacyInformation` / `OutputImageSensitiveContentDetected.PrivacyInformation`
 *   →「输入/输出图片可能包含真人」：**输入侧隐私/肖像检测**，改提示词或改尺寸都无效，只能换输入图。
 * - `OutputImageSensitiveContentDetected.PolicyViolation`
 *   →「生成的图片可能涉及版权限制」：**版权/内容审核**，换参考图、精简提示词、原样重试都可能有效。
 *
 * 之前两者合并成一条提示，会把「真人改图」误导向版权问题；这里拆成两条独立提示。
 * 平台级安全策略无法关闭，两类错误都与输出尺寸无关。
 */
enum class ArkErrorKind {
  /** 模型不存在 / 未开通 / 已下线 / 区域不对 */
  MODEL_UNAVAILABLE,
  /** 真人隐私、肖像、深度伪造类拒绝 */
  REAL_PERSON_PRIVACY,
  /** 版权 / 品牌 / 角色 / 敏感内容审核 */
  COPYRIGHT_POLICY,
  /** 安心体验免费额度耗尽 */
  SAFE_EXPERIENCE_QUOTA,
  /** API Key 无效 */
  INVALID_KEY,
  /** 未归类：不追加提示 */
  OTHER,
}

object ArkErrorHint {

  /** 按错误文案归类；顺序即优先级（真人隐私先于泛化的敏感/版权文案） */
  fun classify(message: String): ArkErrorKind {
    val m = message.lowercase()
    return when {
      m.contains("does not exist or you do not have access") -> ArkErrorKind.MODEL_UNAVAILABLE
      isRealPerson(m) -> ArkErrorKind.REAL_PERSON_PRIVACY
      isCopyrightOrSensitive(m) -> ArkErrorKind.COPYRIGHT_POLICY
      m.contains("usage limit") || m.contains("safe experience") ||
        m.contains("has been paused") -> ArkErrorKind.SAFE_EXPERIENCE_QUOTA
      m.contains("invalid api key") || m.contains("unauthorized") ||
        m.contains("authentication") -> ArkErrorKind.INVALID_KEY
      else -> ArkErrorKind.OTHER
    }
  }

  /** 直接给 UI 用：已包含前导换行；OTHER 返回空串 */
  fun hint(message: String): String = hintFor(classify(message))

  fun hintFor(kind: ArkErrorKind): String = when (kind) {
    ArkErrorKind.MODEL_UNAVAILABLE ->
      "\n\n方舟说这个模型不可用，按下面顺序排查：\n" +
        "1) 模型可能已经下线：Seedream 4.5（doubao-seedream-4-5-251128）等型号" +
        "已于 2026-11-24 14:00 随方舟第 10 批下线公告停服，只能改选其它模型；\n" +
        "2) 该模型没在「火山方舟控制台 → 开通管理」里开通；\n" +
        "3) Base URL 区域不对，应填 https://ark.cn-beijing.volces.com/api/v3。\n" +
        "本 App 已移除 4.5，旧设置会自动落到 Seedream 4.0；也可切到 Seedream 5.5 或 Qwen。"

    ArkErrorKind.REAL_PERSON_PRIVACY ->
      "\n\n这是方舟的真人隐私 / 肖像检测（PrivacyInformation 类），不是「模型不支持真人改图」，也不是尺寸或参数问题。\n" +
        "官方口径：「输入图片可能包含真人，请您更换后重试」。模型本身支持人像改图（5.5 官方演示就是围绕同一人物连续编辑），" +
        "是输入侧隐私策略把这张参考图拦了。\n" +
        "注意：命中后改提示词、改尺寸、原样重试同一张图都无效，只能换输入图。\n" +
        "建议：① 换一张不含可识别真人脸的参考图，或把人物做风格化 / 卡通化处理；\n" +
        "② 避开名人、明星、公众人物照片（写实 AI 人脸也可能触发）；\n" +
        "③ 若确认是自己有权使用的素材仍被误判，把 Request ID 提交方舟工单。\n" +
        "急用可先用 Qwen 3.0 Pro 或 Seedream 4.0 出图。"

    ArkErrorKind.COPYRIGHT_POLICY ->
      "\n\n这不是尺寸问题，也不是「不支持真人改图」，是方舟的输出侧版权 / 内容审核拦截了结果（PolicyViolation 类）。\n" +
        "官方口径：「生成的图片可能涉及版权限制，请您更换输入内容后重试」。2160×3840 是官方允许的 4K 9:16 尺寸，" +
        "改小尺寸没用，平台侧过滤也无法关闭。\n" +
        "建议：① 换一张参考图，去掉品牌、Logo、影视 / 动漫角色等受版权保护的元素；\n" +
        "② 精简提示词里可能指向具体 IP、作品或公众人物的描述；\n" +
        "③ 原样重试一次（文案用的是 may，生成有随机性，可能只是误判）。\n" +
        "若仍失败，把 Request ID 提交方舟工单；或先用 Qwen 3.0 / Seedream 4.0 出图。"

    ArkErrorKind.SAFE_EXPERIENCE_QUOTA ->
      "\n\n方舟「安心体验」的免费额度用完了，模型服务被自动暂停。\n" +
        "去火山方舟控制台 → 开通管理，把该模型的「安心体验」关闭（改为按量付费）或调整额度，然后重试。\n" +
        "也可以先用百炼 Qwen 出图。"

    ArkErrorKind.INVALID_KEY ->
      "\n\n方舟 Key 无效：确认是在「API Key 管理」创建的长效 Key（不是 AccessKey/SecretKey）。"

    ArkErrorKind.OTHER -> ""
  }

  private fun isRealPerson(m: String): Boolean =
    m.contains("privacyinformation") || m.contains("privacy information") ||
      m.contains("real person") || m.contains("real people") ||
      m.contains("real human") || m.contains("deepfake") ||
      m.contains("真人") || m.contains("肖像") || m.contains("人像")

  private fun isCopyrightOrSensitive(m: String): Boolean =
    m.contains("copyright") || m.contains("policyviolation") ||
      m.contains("sensitive information") || m.contains("sensitive content") ||
      m.contains("sensitivecontentdetected") || m.contains("版权") || m.contains("敏感")
}
