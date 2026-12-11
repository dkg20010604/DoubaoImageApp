package com.doubao.imageapp.data.settings

/** 一条「风格灵感」：显示用的 label + 点一下填入输入框的提示词片段 */
data class StylePreset(
  val label: String,
  val prompt: String,
)

/**
 * 风格预设的解析与序列化。
 *
 * 存成一个字符串（每行 `label|prompt`）而不是 JSON，是为了不引额外依赖、
 * 且 SharedPreferences 里一行人类可读。
 */
object StylePresets {

  val DEFAULT: List<StylePreset> = listOf(
    StylePreset("🔥 热门", "流行爆款风格"),
    StylePreset("🎨 卡通", "3D 卡通渲染"),
    StylePreset("📷 写真", "真实摄影质感"),
    StylePreset("❄️ 冬日", "冬日氛围感"),
    StylePreset("🌆 赛博", "赛博朋克夜景"),
    StylePreset("🖼 海报", "商业海报排版"),
  )

  /** 空串 → 用默认；解析失败的行直接跳过 */
  fun parse(raw: String): List<StylePreset> {
    if (raw.isBlank()) return DEFAULT
    val list = raw.lineSequence()
      .mapNotNull { line ->
        val idx = line.indexOf('|')
        if (idx <= 0) return@mapNotNull null
        val label = line.substring(0, idx).trim()
        val prompt = line.substring(idx + 1).trim()
        if (label.isEmpty() || prompt.isEmpty()) null else StylePreset(label, prompt)
      }
      .toList()
    return if (list.isEmpty()) DEFAULT else list
  }

  fun serialize(presets: List<StylePreset>): String =
    presets.joinToString("\n") { "${it.label}|${it.prompt}" }
}
