package com.doubao.imageapp.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSessionIdTest {

  private val seed = "ses_78213a48a1b24c8e9f0d3a5b6c7e8f90"
  private val uriA = "content://media/external/images/media/1001"
  private val uriB = "content://media/external/images/media/1002"

  @Test
  fun `同一张图始终复用同一个session`() {
    val first = ChatSessionId.forImage(seed, uriA)
    repeat(20) { assertEquals(first, ChatSessionId.forImage(seed, uriA)) }
  }

  @Test
  fun `换图片就换session`() {
    assertNotEquals(
      ChatSessionId.forImage(seed, uriA),
      ChatSessionId.forImage(seed, uriB),
    )
  }

  @Test
  fun `不同安装不会撞到同一条会话`() {
    assertNotEquals(
      ChatSessionId.forImage(seed, uriA),
      ChatSessionId.forImage("ses_other_install", uriA),
    )
  }

  @Test
  fun `格式为ses加24位小写hex`() {
    val id = ChatSessionId.forImage(seed, uriA)
    assertTrue("应以 ses_ 开头：$id", id.startsWith("ses_"))
    val hex = id.removePrefix("ses_")
    assertEquals(24, hex.length)
    assertTrue("应全为小写十六进制：$hex", hex.all { it in '0'..'9' || it in 'a'..'f' })
  }

  @Test
  fun `空种子与空URI也能稳定派生`() {
    assertEquals(ChatSessionId.forImage("", ""), ChatSessionId.forImage("", ""))
    assertNotEquals(ChatSessionId.forImage("", ""), ChatSessionId.forImage("", uriA))
  }
}
