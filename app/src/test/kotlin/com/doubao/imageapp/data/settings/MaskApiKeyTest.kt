package com.doubao.imageapp.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class MaskApiKeyTest {

  @Test
  fun `掩码格式为 sk-****尾四位`() {
    assertEquals("sk-****abcd", maskApiKey("sk-1234567890abcd"))
    assertEquals("sk-****abcd", maskApiKey("  sk-1234567890abcd  "))
  }

  @Test
  fun `非 sk 前缀也能掩码`() {
    assertEquals("****wxyz", maskApiKey("abcdefghijklwxyz"))
  }

  @Test
  fun `空与过短的 Key 不泄露内容`() {
    assertEquals("", maskApiKey(""))
    assertEquals("", maskApiKey("   "))
    assertEquals("sk-****", maskApiKey("sk-"))
    assertEquals("****", maskApiKey("ab"))
  }
}
