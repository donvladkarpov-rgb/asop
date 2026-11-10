package ru.asop.terminal.util

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * Промпт 011: утилитный JSON-сериализатор для [Object] → String через singleton Moshi.
 * Используется SessionFlowViewModel и SyncWorker.
 */
object JsonUtil {
    val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    fun encode(value: Any?): String {
        if (value == null) return ""
        val adapter = moshi.adapter(value.javaClass)
        return adapter.toJson(value) ?: ""
    }
}
