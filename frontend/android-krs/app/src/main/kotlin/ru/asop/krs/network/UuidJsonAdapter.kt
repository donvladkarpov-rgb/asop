package ru.asop.krs.network

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import java.util.UUID

class UuidJsonAdapter : JsonAdapter<UUID>() {
    override fun fromJson(reader: JsonReader): UUID? {
        return if (reader.peek() == JsonReader.Token.NULL) {
            reader.nextNull()
        } else {
            UUID.fromString(reader.nextString())
        }
    }

    override fun toJson(writer: JsonWriter, value: UUID?) {
        writer.value(value?.toString())
    }
}
