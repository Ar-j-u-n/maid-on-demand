package com.maidondemand.builtin

import com.maidondemand.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * One part of the built-in backend's state, kept as JSON under [key] so it survives the app being closed. A value
 * that no longer reads (an older shape) starts over from [empty], as a fresh install would.
 */
internal class Saved<T>(
    private val store: KeyValueStore,
    private val key: String,
    private val serializer: KSerializer<T>,
    private val empty: () -> T,
) {
    private val mutex = Mutex()
    private var value: T = store.getString(key)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() } ?: empty()

    suspend fun get(): T = mutex.withLock { value }

    /** Changes the state under the lock and saves it; answers with what [transform] made. */
    suspend fun <R> change(transform: (T) -> Pair<T, R>): R = mutex.withLock {
        val (next, result) = transform(value)
        if (next != value) {
            value = next
            store.putString(key, json.encodeToString(serializer, next))
        }
        result
    }

    suspend fun update(transform: (T) -> T) = change { transform(it) to Unit }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
