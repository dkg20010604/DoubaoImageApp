package com.doubao.imageapp.core.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiImagePromptTest {

  @Test
  fun `只有一张图时原样返回用户指令`() {
    val prompt = MultiImagePrompt.build("  把背景换成海边  ", imageCount = 1)
    assertEquals("把背景换成海边", prompt)
    assertEquals(true, !prompt.contains("主图"))
  }

  @Test
  fun `多图时标明第 1 张为主图并列出参考图序号`() {
    val prompt = MultiImagePrompt.build("让图 1 的两个人换上图 2 的衣服", imageCount = 3)
    assertTrue(prompt.contains("以图 1 为主图"))
    assertTrue(prompt.contains("图 2、图 3"))
    assertTrue(prompt.contains("修改要求：让图 1 的两个人换上图 2 的衣服"))
  }

  @Test
  fun `最多 6 张时参考图编号连续且不越界`() {
    val prompt = MultiImagePrompt.build("合成一张海报", imageCount = MultiImagePrompt.MAX_IMAGES)
    assertTrue(prompt.contains("图 2、图 3、图 4、图 5、图 6"))
    assertTrue(!prompt.contains("图 7"))
  }

  @Test
  fun `用户指令两端的空白被去掉`() {
    val prompt = MultiImagePrompt.build("\n  合成一张海报  \n", imageCount = 2)
    assertTrue(prompt.endsWith("修改要求：合成一张海报"))
  }
}
