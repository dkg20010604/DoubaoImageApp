package com.doubao.imageapp.data.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {

  @Test
  fun `生成后自动保存默认开启`() {
    // 老版本没有 auto_save 这个 key，readFromPrefs 会回落到该默认值 → 装上新版即自动保存
    assertTrue(AppSettings().autoSave)
  }

  @Test
  fun `自动保存可在设置页关闭且不影响其他默认值`() {
    val s = AppSettings().copy(autoSave = false)
    assertFalse(s.autoSave)
    assertFalse(s.watermark)
  }

  @Test
  fun `跳过提示词增强默认关闭且可独立开启`() {
    assertFalse("默认仍走提示词增强", AppSettings().skipPromptEnhance)
    val s = AppSettings().copy(skipPromptEnhance = true)
    assertTrue(s.skipPromptEnhance)
    assertTrue("开启跳过增强不影响自动保存默认值", s.autoSave)
  }
}
