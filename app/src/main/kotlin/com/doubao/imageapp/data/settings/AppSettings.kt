package com.doubao.imageapp.data.settings

import com.doubao.imageapp.data.model.ModelCatalog
import java.security.MessageDigest

data class AppSettings(
  val arkApiKey: String = "",
  val arkBaseUrl: String = "https://ark.cn-beijing.volces.com/api/v3",
  val imageModelId: String = ModelCatalog.defaultImageModelId,
  val chatApiKey: String = "",
  val chatBaseUrl: String = "https://api.deepseek.com",
  val chatModelId: String = ModelCatalog.defaultChatModelId,
  val candidateCount: Int = 3,
  val watermark: Boolean = false,
  /** 生成成功后自动写入相册（默认开）；关闭后仍可手动点「保存到相册」 */
  val autoSave: Boolean = true,
  /** 跳过 DeepSeek 提示词增强：直接用用户原文进入选模型阶段（默认关） */
  val skipPromptEnhance: Boolean = false,
  // 透明背景已改为「候选提示词页按输入图格式门控」的会话态开关（FlowUiState），
  // 不再持久化：避免上次残留的 true 让非 PNG 输入误发 background=transparent。
  // 默认生图 provider：阿里云百炼 Qwen；Ark 保留为可选第二 provider
  val qwenApiKey: String = "",
  val qwenBaseUrl: String = "https://dashscope.aliyuncs.com",
  // ---- 自定义增强模型（OpenAI 兼容：中转站 / 自建 vLLM / Ollama / 其它厂商）----
  val chatUseCustom: Boolean = false,
  val customChatBaseUrl: String = "",
  val customChatModelId: String = "",
  val customChatApiKey: String = "",
  val customChatSupportsVision: Boolean = true,
  /** 安装级种子：OpenCode Go 通道的固定 session，同时作为按图派生 session 的盐 */
  val chatSessionId: String = "",

  /** 风格灵感预设，序列化成 label|prompt 每行一条 */
  val stylePresetsRaw: String = StylePresets.serialize(StylePresets.DEFAULT),
)

/**
 * OpenCode Go 通道的 `x-opencode-session` 派生：
 * - 以「安装级种子 + 图片 URI」做 SHA-256，取前 12 字节 → 稳定且不会跨安装撞车；
 * - 同一张图（同一 URI）永远得到同一个 session，复用会话与提示词缓存；
 * - 换图即换 session，不同图片的上下文互不串味；
 * - 纯函数、无需落盘，冷启动后同一张图仍复用同一条会话。
 */
object ChatSessionId {
  fun forImage(seed: String, imageUri: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
      .digest("$seed|$imageUri".toByteArray(Charsets.UTF_8))
    return "ses_" + digest.take(12).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
  }
}
