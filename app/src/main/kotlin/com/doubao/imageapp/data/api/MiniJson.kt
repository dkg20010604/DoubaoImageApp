package com.doubao.imageapp.data.api

/**
 * 极简 JSON 读取器 + 字符串转义工具。
 *
 * 为什么手写而不用 kotlinx.serialization-json：
 * 插件（kotlin-serialization）只带编译器，`kotlinx-serialization-json` 运行时并不在依赖里
 * （只有 navigation3 传递引入的 serialization-core），而本层被禁止改 build.gradle.kts。
 * 这里只读少量字段、不写完整序列化框架，零依赖且可直接喂字符串单测。
 */
internal object MiniJson {

  /** 严格解析（必须整段是合法 JSON）；失败返回 null */
  fun parseOrNull(text: String): Any? = try {
    val parser = Parser(text)
    val value = parser.parseValue()
    parser.expectEnd()
    value
  } catch (t: Throwable) {
    null
  }

  private class Parser(private val text: String) {
    private var index = 0

    fun parseValue(): Any? {
      skipWhitespace()
      require(index < text.length) { "empty json" }
      return when (text[index]) {
        '{' -> parseObject()
        '[' -> parseArray()
        '"' -> parseString()
        't' -> parseLiteral("true", true)
        'f' -> parseLiteral("false", false)
        'n' -> parseLiteral("null", null)
        else -> parseNumberOrFail()
      }
    }

    fun expectEnd() {
      skipWhitespace()
      require(index >= text.length) { "trailing character at $index" }
    }

    private fun parseObject(): Map<String, Any?> {
      index++ // {
      val result = LinkedHashMap<String, Any?>()
      skipWhitespace()
      if (peek() == '}') {
        index++
        return result
      }
      while (true) {
        skipWhitespace()
        require(peek() == '"') { "object key must be string at $index" }
        val key = parseString()
        skipWhitespace()
        require(peek() == ':') { "expect ':' at $index" }
        index++
        result[key] = parseValue()
        skipWhitespace()
        when (peek()) {
          ',' -> index++
          '}' -> {
            index++
            return result
          }
          else -> throw IllegalArgumentException("expect ',' or '}' at $index")
        }
      }
    }

    private fun parseArray(): List<Any?> {
      index++ // [
      val result = ArrayList<Any?>()
      skipWhitespace()
      if (peek() == ']') {
        index++
        return result
      }
      while (true) {
        result.add(parseValue())
        skipWhitespace()
        when (peek()) {
          ',' -> index++
          ']' -> {
            index++
            return result
          }
          else -> throw IllegalArgumentException("expect ',' or ']' at $index")
        }
      }
    }

    private fun parseString(): String {
      index++ // "
      val sb = StringBuilder()
      while (index < text.length) {
        when (val ch = text[index]) {
          '"' -> {
            index++
            return sb.toString()
          }
          '\\' -> {
            index++
            require(index < text.length) { "bad escape" }
            when (val esc = text[index]) {
              '"' -> sb.append('"')
              '\\' -> sb.append('\\')
              '/' -> sb.append('/')
              'b' -> sb.append('\b')
              'f' -> sb.append('\u000C')
              'n' -> sb.append('\n')
              'r' -> sb.append('\r')
              't' -> sb.append('\t')
              'u' -> {
                require(index + 4 < text.length) { "bad unicode escape" }
                val hex = text.substring(index + 1, index + 5)
                sb.append(hex.toInt(16).toChar())
                index += 4
              }
              else -> throw IllegalArgumentException("unsupported escape \\$esc")
            }
            index++
          }
          else -> {
            sb.append(ch)
            index++
          }
        }
      }
      throw IllegalArgumentException("unterminated string")
    }

    private fun parseNumberOrFail(): Any {
      val start = index
      if (peek() == '-' || peek() == '+') index++
      while (index < text.length && text[index].isDigit()) index++
      var isDouble = false
      if (index < text.length && text[index] == '.') {
        isDouble = true
        index++
        while (index < text.length && text[index].isDigit()) index++
      }
      if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
        isDouble = true
        index++
        if (index < text.length && (text[index] == '-' || text[index] == '+')) index++
        while (index < text.length && text[index].isDigit()) index++
      }
      require(index > start) { "unexpected character '${text[start]}' at $start" }
      val literal = text.substring(start, index)
      return if (isDouble) {
        literal.toDoubleOrNull() ?: throw IllegalArgumentException("bad number $literal")
      } else {
        literal.toLongOrNull() ?: literal.toDoubleOrNull() ?: throw IllegalArgumentException("bad number $literal")
      }
    }

    private fun parseLiteral(literal: String, value: Any?): Any? {
      require(text.startsWith(literal, index)) { "bad literal at $index" }
      index += literal.length
      return value
    }

    private fun peek(): Char {
      require(index < text.length) { "unexpected end" }
      return text[index]
    }

    private fun skipWhitespace() {
      while (index < text.length && text[index].isWhitespace()) index++
    }
  }
}

/** 去掉 base64 里的空白/换行（Android Base64.DEFAULT 会每 76 字符插换行，直接塞 data URL 会失效） */
internal fun String.base64Compact(): String = filterNot { it.isWhitespace() }

/** JSON 字符串转义（含引号本身） */
internal fun jsonQuote(value: String): String {
  val sb = StringBuilder(value.length + 2)
  sb.append('"')
  for (ch in value) {
    when (ch) {
      '"' -> sb.append("\\\"")
      '\\' -> sb.append("\\\\")
      '\n' -> sb.append("\\n")
      '\r' -> sb.append("\\r")
      '\t' -> sb.append("\\t")
      '\b' -> sb.append("\\b")
      '\u000C' -> sb.append("\\f")
      else -> if (ch < ' ') {
        sb.append("\\u").append(String.format("%04x", ch.code))
      } else {
        sb.append(ch)
      }
    }
  }
  sb.append('"')
  return sb.toString()
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.asObjectMap(): Map<String, Any?> = this as? Map<String, Any?> ?: emptyMap()

/** 取 key 对应的对象；兼容数字/布尔混入 */
internal fun Map<String, Any?>.childObject(vararg keys: String): Map<String, Any?> {
  for (key in keys) {
    val value = this[key]
    if (value is Map<*, *>) return value.asObjectMap()
  }
  return emptyMap()
}

internal fun Any?.asStringOrNull(): String? = when (this) {
  null -> null
  is String -> this
  is Number -> if (this.toDouble() == toLong().toDouble()) toLong().toString() else toString()
  is Boolean -> toString()
  else -> null
}

/** 按顺序找第一个非空字符串字段 */
internal fun Map<String, Any?>.text(vararg keys: String): String? {
  for (key in keys) {
    val value = this[key]?.asStringOrNull()
    if (!value.isNullOrBlank()) return value
  }
  return null
}

internal fun Map<String, Any?>.number(vararg keys: String): Double? {
  for (key in keys) {
    val raw = this[key]
    when (raw) {
      is Number -> return raw.toDouble()
      is String -> raw.trim().toDoubleOrNull()?.let { return it }
      else -> Unit
    }
  }
  return null
}

internal fun Map<String, Any?>.array(vararg keys: String): List<Any?>? {
  for (key in keys) {
    val value = this[key]
    if (value is List<*>) return value
  }
  return null
}

internal fun Map<String, Any?>.bool(vararg keys: String): Boolean? {
  for (key in keys) {
    when (val raw = this[key]) {
      is Boolean -> return raw
      is String -> when (raw.trim().lowercase()) {
        "true" -> return true
        "false" -> return false
      }
      else -> Unit
    }
  }
  return null
}
