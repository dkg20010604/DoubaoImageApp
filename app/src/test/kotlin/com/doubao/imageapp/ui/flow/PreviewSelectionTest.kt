package com.doubao.imageapp.ui.flow

import org.junit.Assert.assertEquals
import org.junit.Test

/** 多图模式下删除参考图后，下方大图区选中下标的重算规则 */
class PreviewSelectionTest {

  @Test
  fun `删掉正选中的参考图时回到主图`() {
    // 图 3（extras[1]，对应下标 2）被删除
    assertEquals(0, nextSelectedPreviewIndex(selected = 2, removedExtraIndex = 1))
    assertEquals(0, nextSelectedPreviewIndex(selected = 1, removedExtraIndex = 0))
  }

  @Test
  fun `删掉选中项之前的参考图时整体前移一位`() {
    assertEquals(3, nextSelectedPreviewIndex(selected = 4, removedExtraIndex = 1))
    assertEquals(1, nextSelectedPreviewIndex(selected = 2, removedExtraIndex = 0))
  }

  @Test
  fun `删掉选中项之后的参考图时选中不变`() {
    assertEquals(2, nextSelectedPreviewIndex(selected = 2, removedExtraIndex = 2))
    assertEquals(0, nextSelectedPreviewIndex(selected = 0, removedExtraIndex = 3))
  }

  @Test
  fun `选下标被限制在有效范围内`() {
    val maxIndex = 5 // 1 张主图 + 5 张参考图
    assertEquals(0, (-3).coerceIn(0, maxIndex))
    assertEquals(maxIndex, 9.coerceIn(0, maxIndex))
  }
}
