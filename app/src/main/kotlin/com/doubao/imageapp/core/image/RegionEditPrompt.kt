package com.doubao.imageapp.core.image

import com.doubao.imageapp.core.media.CropRect
import kotlin.math.roundToInt

/**
 * 框选区域编辑的 prompt 拼装（纯逻辑，无 Android 依赖）。
 *
 * 口径来自火山引擎《Doubao-Seedream 5.0 pro 实现交互编辑指南》（2026-12-10 更新）：
 * - 坐标归一化到 1000×1000，取值范围 [0, 999]，左上角 (0,0)、右下角 (999,999)；
 * - 框选用 `<bbox>x1 y1 x2 y2</bbox>`，x1/y1 是左上角、x2/y2 是右下角；
 * - prompt 写法：`把图 1 <bbox>120 180 640 760</bbox> 区域替换成花园`。
 *
 * 本 App 只有一张输入图，所以图号固定为「图 1」。
 */
object RegionEditPrompt {
  private const val IMAGE_LABEL = "图 1"

  /** 归一化坐标（0..1）→ 官方 0..999 整数 */
  fun norm999(value: Float): Int =
    (value.coerceIn(0f, 1f) * 1000f).roundToInt().coerceIn(0, 999)

  /** 生成 `<bbox>...</bbox>` 标记；保证右下角严格大于左上角（否则模型无法定位区域） */
  fun bboxToken(rect: CropRect): String {
    val x1 = norm999(rect.left)
    val y1 = norm999(rect.top)
    val x2 = norm999(rect.right).coerceAtLeast(x1 + 1).coerceAtMost(999)
    val y2 = norm999(rect.bottom).coerceAtLeast(y1 + 1).coerceAtMost(999)
    return "<bbox>$x1 $y1 $x2 $y2</bbox>"
  }

  /**
   * 用户指令 + 框选区域 → 最终 prompt。
   *
   * 用户只需要写动作本身（如「替换成花园」「改成红帽子」），图号与 bbox 由本函数补齐，
   * 避免用户把「把图 1…」写重复导致模型定位错乱。
   */
  fun build(instruction: String, rect: CropRect): String {
    val action = instruction.trim().trimEnd('。', '.').trim()
    return if (action.isEmpty()) {
      "把$IMAGE_LABEL ${bboxToken(rect)} 区域保持原样，仅重绘框内内容"
    } else {
      "把$IMAGE_LABEL ${bboxToken(rect)} 区域$action，框外内容严格保持不变"
    }
  }
}
