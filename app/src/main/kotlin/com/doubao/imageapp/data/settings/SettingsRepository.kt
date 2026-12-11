package com.doubao.imageapp.data.settings

import android.content.Context
import android.content.SharedPreferences
import com.doubao.imageapp.data.model.ModelCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Key 用 Android Keystore AES-GCM 加密后 Base64 存 SharedPreferences；
 * 任何分支都不打印 Key，也不把明文 Key 写进任何全局状态以外的位置。
 */
class SettingsRepository(context: android.content.Context) {

  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val secureStore = SecureStore()
  private val lock = Any()

  private val _settings = MutableStateFlow(readFromPrefs())
  val settings: StateFlow<AppSettings> = _settings.asStateFlow()

  /** 读改写；StateFlow 立即反映新值，随后异步落盘 */
  fun update(block: (AppSettings) -> AppSettings) {
    synchronized(lock) {
      val next = sanitize(block(_settings.value))
      persist(next)
      _settings.value = next
    }
  }

  /** "sk-1234567890abcd" -> "sk-****abcd"；空 Key 返回空串 */
  fun maskedKey(raw: String): String = maskApiKey(raw)

  private fun readFromPrefs(): AppSettings {
    // OpenCode Go 要求每条请求带 x-opencode-session；首次生成后固定下来
    val sessionId = prefs.getString(KEY_CHAT_SESSION, null)?.takeIf { it.isNotBlank() }
      ?: ("ses_" + java.util.UUID.randomUUID().toString().replace("-", "")).also {
        prefs.edit().putString(KEY_CHAT_SESSION, it).apply()
      }
    val defaults = AppSettings()
    return sanitize(
      AppSettings(
        arkApiKey = secureStore.decrypt(prefs.getString(KEY_ARK_API_KEY, "").orEmpty()),
        arkBaseUrl = prefs.getString(KEY_ARK_BASE_URL, defaults.arkBaseUrl).orEmpty(),
        imageModelId = prefs.getString(KEY_IMAGE_MODEL_ID, defaults.imageModelId).orEmpty(),
        chatApiKey = secureStore.decrypt(prefs.getString(KEY_CHAT_API_KEY, "").orEmpty()),
        chatBaseUrl = prefs.getString(KEY_CHAT_BASE_URL, defaults.chatBaseUrl).orEmpty(),
        chatModelId = prefs.getString(KEY_CHAT_MODEL_ID, defaults.chatModelId).orEmpty(),
        candidateCount = prefs.getInt(KEY_CANDIDATE_COUNT, defaults.candidateCount),
        watermark = prefs.getBoolean(KEY_WATERMARK, defaults.watermark),
        autoSave = prefs.getBoolean(KEY_AUTO_SAVE, defaults.autoSave),
        skipPromptEnhance = prefs.getBoolean(KEY_SKIP_PROMPT_ENHANCE, defaults.skipPromptEnhance),
        qwenApiKey = secureStore.decrypt(prefs.getString(KEY_QWEN_API_KEY, "").orEmpty()),
        qwenBaseUrl = prefs.getString(KEY_QWEN_BASE_URL, defaults.qwenBaseUrl).orEmpty(),
        stylePresetsRaw = prefs.getString(KEY_STYLE_PRESETS, defaults.stylePresetsRaw).orEmpty(),
        chatUseCustom = prefs.getBoolean(KEY_CHAT_USE_CUSTOM, defaults.chatUseCustom),
        customChatBaseUrl = prefs.getString(KEY_CUSTOM_CHAT_BASE, defaults.customChatBaseUrl).orEmpty(),
        customChatModelId = prefs.getString(KEY_CUSTOM_CHAT_MODEL, defaults.customChatModelId).orEmpty(),
        customChatApiKey = secureStore.decrypt(prefs.getString(KEY_CUSTOM_CHAT_KEY, "").orEmpty()),
        customChatSupportsVision = prefs.getBoolean(KEY_CUSTOM_CHAT_VISION, defaults.customChatSupportsVision),
        chatSessionId = sessionId,
      ),
    )
  }

  private fun persist(settings: AppSettings) {
    val editor = prefs.edit()
    putSecret(editor, KEY_ARK_API_KEY, settings.arkApiKey)
    putSecret(editor, KEY_QWEN_API_KEY, settings.qwenApiKey)
    putSecret(editor, KEY_CHAT_API_KEY, settings.chatApiKey)
    editor.putString(KEY_ARK_BASE_URL, settings.arkBaseUrl)
    editor.putString(KEY_QWEN_BASE_URL, settings.qwenBaseUrl)
    editor.putString(KEY_IMAGE_MODEL_ID, settings.imageModelId)
    editor.putString(KEY_CHAT_BASE_URL, settings.chatBaseUrl)
    editor.putString(KEY_CHAT_MODEL_ID, settings.chatModelId)
    editor.putInt(KEY_CANDIDATE_COUNT, settings.candidateCount)
    editor.putBoolean(KEY_WATERMARK, settings.watermark)
    editor.putBoolean(KEY_AUTO_SAVE, settings.autoSave)
    editor.putBoolean(KEY_SKIP_PROMPT_ENHANCE, settings.skipPromptEnhance)
    editor.putString(KEY_STYLE_PRESETS, settings.stylePresetsRaw)
    editor.putBoolean(KEY_CHAT_USE_CUSTOM, settings.chatUseCustom)
    editor.putString(KEY_CUSTOM_CHAT_BASE, settings.customChatBaseUrl)
    editor.putString(KEY_CUSTOM_CHAT_MODEL, settings.customChatModelId)
    putSecret(editor, KEY_CUSTOM_CHAT_KEY, settings.customChatApiKey)
    editor.putBoolean(KEY_CUSTOM_CHAT_VISION, settings.customChatSupportsVision)
    editor.apply()
  }

  private fun putSecret(editor: SharedPreferences.Editor, key: String, raw: String) {
    if (raw.isEmpty()) {
      editor.remove(key)
      return
    }
    val encrypted = secureStore.encrypt(raw)
    if (encrypted.isEmpty()) {
      // 加密不可用：宁可不落盘，也绝不写明文
      editor.remove(key)
    } else {
      editor.putString(key, encrypted)
    }
  }

  /** 修正非法值：未知模型回落到默认、数量夹到 1..8、URL 去空白 */
  private fun sanitize(settings: AppSettings): AppSettings {
    val defaults = AppSettings()
    return settings.copy(
      arkBaseUrl = settings.arkBaseUrl.trim().ifEmpty { defaults.arkBaseUrl },
      qwenBaseUrl = settings.qwenBaseUrl.trim().ifEmpty { defaults.qwenBaseUrl },
      chatBaseUrl = settings.chatBaseUrl.trim().ifEmpty { defaults.chatBaseUrl },
      imageModelId = if (ModelCatalog.imageModel(settings.imageModelId) != null) {
        settings.imageModelId
      } else {
        ModelCatalog.defaultImageModelId
      },
      chatModelId = if (ModelCatalog.chatModel(settings.chatModelId) != null) {
        settings.chatModelId
      } else {
        ModelCatalog.defaultChatModelId
      },
      candidateCount = settings.candidateCount.coerceIn(1, 8),
    )
  }

  private companion object {
    const val PREFS_NAME = "doubao_image_app_settings"
    const val KEY_ARK_API_KEY = "ark_api_key_enc"
    const val KEY_ARK_BASE_URL = "ark_base_url"
    const val KEY_QWEN_API_KEY = "qwen_api_key_enc"
    const val KEY_QWEN_BASE_URL = "qwen_base_url"
    const val KEY_IMAGE_MODEL_ID = "image_model_id"
    const val KEY_CHAT_API_KEY = "chat_api_key_enc"
    const val KEY_CHAT_BASE_URL = "chat_base_url"
    const val KEY_CHAT_MODEL_ID = "chat_model_id"
    const val KEY_CANDIDATE_COUNT = "candidate_count"
    const val KEY_WATERMARK = "watermark"
    /** 生图成功后自动保存；老版本无此 key 时回落默认 true（立即生效，无需用户去设置页打开） */
    const val KEY_AUTO_SAVE = "auto_save"
    /** 跳过 DeepSeek 提示词增强；老版本无此 key 时回落默认 false */
    const val KEY_SKIP_PROMPT_ENHANCE = "skip_prompt_enhance"
    // 遗留 key：旧版本把「透明背景」存成全局开关，真机上残留 true 会让非 PNG 输入
    // 误发 background=transparent。现已改为候选页按输入图格式门控的会话态开关，
    // 此 key 不再读写，仅保留常量名以免误当成新字段重复启用。
    const val KEY_STYLE_PRESETS = "style_presets"
    const val KEY_CHAT_USE_CUSTOM = "chat_use_custom"
    const val KEY_CUSTOM_CHAT_BASE = "custom_chat_base"
    const val KEY_CUSTOM_CHAT_MODEL = "custom_chat_model"
    const val KEY_CUSTOM_CHAT_KEY = "custom_chat_key_enc"
    const val KEY_CUSTOM_CHAT_VISION = "custom_chat_vision"
    const val KEY_CHAT_SESSION = "chat_session_id"
  }
}

/** "sk-1234567890abcd" -> "sk-****abcd"；不足 5 位只保留掩码 */
internal fun maskApiKey(raw: String): String {
  val key = raw.trim()
  if (key.isEmpty()) return ""
  val prefix = if (key.startsWith("sk-")) "sk-" else ""
  if (key.length <= 4) return "$prefix****"
  return "$prefix****${key.takeLast(4)}"
}
