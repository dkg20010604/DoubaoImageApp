package com.doubao.imageapp.data.api

sealed interface ApiResult<out T> {
  data class Ok<T>(val value: T) : ApiResult<T>

  /** httpCode 为 0 表示没走到 HTTP（解析失败 / 网络异常 / 业务错误） */
  data class Err(val httpCode: Int, val message: String, val raw: String? = null) : ApiResult<Nothing>
}

internal const val RAW_SNAPSHOT_LIMIT = 4000

internal fun String.snapshot(): String = if (length <= RAW_SNAPSHOT_LIMIT) this else take(RAW_SNAPSHOT_LIMIT) + "…"
