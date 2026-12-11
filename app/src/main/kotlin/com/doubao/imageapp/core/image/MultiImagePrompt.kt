package com.doubao.imageapp.core.image

/**
 * 参考图用途标签：决定多图提示词里怎么点名这一张图。
 *
 * 对应官方的多图场景写法（火山方舟《提示词指南》、百炼《Qwen-Image-Edit 指南》）：
 * ELEMENT→「让图一人物穿上图二的服装」，STYLE→「参考图二的风格，对图一进行风格转换」，
 * BACKGROUND→「将图 1 中的角色放入图 2 的背景中」，POSE→「按图 3 的姿势坐下」。
 * AUTO 是兜底默认值，不设标签时提示词与旧版逐字一致。
 */
enum class ReferenceRole(val label: String) {
  AUTO("自动"),
  ELEMENT("元素·服装"),
  STYLE("风格"),
  COLOR("配色"),
  BACKGROUND("背景"),
  POSE("姿势·构图"),
  ;

  /** 缩略图角标、标题栏用的短词 */
  val shortLabel: String
    get() = when (this) {
      AUTO -> "自动"
      ELEMENT -> "元素"
      STYLE -> "风格"
      COLOR -> "配色"
      BACKGROUND -> "背景"
      POSE -> "姿势"
    }
}

/** 单张参考图的用途描述（纯数据，不依赖 Android，便于单测） */
data class ReferenceSpec(
  val role: ReferenceRole = ReferenceRole.AUTO,
  val note: String = "",
)

/**
 * 多图参考的提示词拼装（纯逻辑，便于单测）。
 *
 * 两家接口的图片入参都是一个**有序数组**（Ark `image[]`、百炼 content 里的多个 image 对象），
 * 顺序即「图 1、图 2…」，所以 [refs] 必须与「主图之后实际发送的图片」逐项对应、
 * 且只能由截断后的列表生成，否则编号错位会改错图。
 *
 * 口径：
 * - 第 1 张永远是主图：出图沿用它的构图/主体，其余图只提供素材、风格、元素；
 * - 全部 AUTO 时沿用旧文案（笼统分组），只要有一张设了标签就切换为「逐张点名」；
 * - 只有 1 张图时不加任何前缀，行为与单图修改完全一致。
 */
object MultiImagePrompt {

  /** 单次最多上传张数（含主图）。UI 与 ViewModel 共用同一常量 */
  const val MAX_IMAGES = 6

  /** 补充说明的最大字数，UI 与拼装逻辑共用，防止长文本撑爆提示词 */
  const val NOTE_LIMIT = 30

  /**
   * 兼容旧调用：按图片张数生成全 AUTO 的用途列表。
   *
   * @param instruction 用户写的修改要求，原样保留在末尾
   * @param imageCount 本次实际发送的图片张数（含主图）
   */
  fun build(instruction: String, imageCount: Int): String =
    build(instruction, List((imageCount - 1).coerceAtLeast(0)) { ReferenceSpec() })

  /**
   * 按用途列表生成提示词。
   *
   * @param instruction 用户写的修改要求，原样保留在末尾
   * @param refs 主图之后**实际发送**的参考图用途，顺序即数组顺序，不含主图
   */
  fun build(instruction: String, refs: List<ReferenceSpec>): String {
    val text = instruction.trim()
    if (refs.isEmpty()) return text

    // 未设置任何标签：保持旧版文案逐字一致（向后兼容，单测不推倒）
    if (refs.all { it.role == ReferenceRole.AUTO }) {
      val names = (2..(refs.size + 1)).joinToString("、") { "图 $it" }
      return "以图 1 为主图，保持图 1 的主体与构图；$names 作为参考素材（可借鉴其中的元素、风格或配色）。" +
        "\n修改要求：$text"
    }

    val sentences = refs.mapIndexed { i, spec -> sentence(i + 2, spec) }.joinToString("；")
    return "以图 1 为基准画面，保持图 1 的主体、构图与其余内容不变。\n$sentences。\n修改要求：$text"
  }

  /** 单张参考图的点名句：必须同时含「图 N」+ 具体对象 + 动作（官方编辑指令公式） */
  private fun sentence(index: Int, spec: ReferenceSpec): String {
    val n = "图 $index"
    val note = cleanNote(spec.note)
    return when (spec.role) {
      ReferenceRole.AUTO -> "$n 作为参考素材（可借鉴其中的元素、风格或配色）"
      ReferenceRole.ELEMENT -> "让图 1 的主体使用 $n 的${note.ifEmpty { "元素/服装/材质" }}"
      ReferenceRole.STYLE -> "参考 $n 的${note.ifEmpty { "风格" }}，对图 1 做风格转换"
      ReferenceRole.COLOR -> "参考 $n 的${note.ifEmpty { "配色" }}"
      ReferenceRole.BACKGROUND -> "将图 1 的主体放入 $n 的${note.ifEmpty { "背景" }}中"
      ReferenceRole.POSE -> "按 $n 的${note.ifEmpty { "姿势/构图" }}调整图 1"
    }
  }

  /** 去掉换行、分号、句号等会破坏句式的字符，并限制长度 */
  fun cleanNote(raw: String): String = raw
    .replace(Regex("[\\r\\n;；。]+"), "")
    .trim()
    .take(NOTE_LIMIT)
    .trim()
}
