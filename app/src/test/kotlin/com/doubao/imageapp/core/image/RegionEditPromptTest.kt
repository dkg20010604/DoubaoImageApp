package com.doubao.imageapp.core.image

import com.doubao.imageapp.core.media.CropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionEditPromptTest {

  @Test
  fun `归一化坐标按官方0到999取整`() {
    assertEquals(0, RegionEditPrompt.norm999(0f))
    assertEquals(999, RegionEditPrompt.norm999(1f))
    assertEquals(120, RegionEditPrompt.norm999(0.12f))
    assertEquals(640, RegionEditPrompt.norm999(0.64f))
    // 越界一律钳制
    assertEquals(0, RegionEditPrompt.norm999(-0.3f))
    assertEquals(999, RegionEditPrompt.norm999(1.5f))
  }

  @Test
  fun `bbox标记使用官方格式且右下角严格大于左上角`() {
    assertEquals(
      "<bbox>120 180 640 760</bbox>",
      RegionEditPrompt.bboxToken(CropRect(0.12f, 0.18f, 0.64f, 0.76f)),
    )
    // 反向输入也要被纠正成左上→右下（norm999 钳制后右下角至少比左上角大 1）
    val reversed = RegionEditPrompt.bboxToken(CropRect(0.8f, 0.9f, 0.2f, 0.1f))
    val nums = reversed.removePrefix("<bbox>").removeSuffix("</bbox>").split(" ").map { it.toInt() }
    assertEquals(4, nums.size)
    assertTrue("x2 > x1", nums[2] > nums[0])
    assertTrue("y2 > y1", nums[3] > nums[1])
  }

  @Test
  fun `整图框选落在0到999之内`() {
    assertEquals("<bbox>0 0 999 999</bbox>", RegionEditPrompt.bboxToken(CropRect.FULL))
  }

  @Test
  fun `prompt带图号与bbox并追加框外不变约束`() {
    val text = RegionEditPrompt.build("替换成花园", CropRect(0.12f, 0.18f, 0.64f, 0.76f))
    assertEquals("把图 1 <bbox>120 180 640 760</bbox> 区域替换成花园，框外内容严格保持不变", text)
  }

  @Test
  fun `空指令有兜底不产生空prompt`() {
    val text = RegionEditPrompt.build("  ", CropRect.FULL)
    assertTrue(text.contains("<bbox>0 0 999 999</bbox>"))
    assertTrue(text.contains("保持原样"))
  }
}
