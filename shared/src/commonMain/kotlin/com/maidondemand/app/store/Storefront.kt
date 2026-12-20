package com.maidondemand.app.store

import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.store.Bootstrap
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.Copy
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.store.StoreService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What the server says the shop is: its words and settings ([bootstrap]) and the services in each city
 * ([catalogues]). Both are kept on the phone, so the app opens with the last copy at once and refreshes
 * it quietly; pages built from them never wait on the network.
 */
class Storefront(private val api: StoreApi, private val store: KeyValueStore) {
    private val _bootstrap = MutableStateFlow(read(KEY_BOOT, Bootstrap.serializer()))
    val bootstrap: StateFlow<Bootstrap?> = _bootstrap.asStateFlow()

    private val _catalogues = MutableStateFlow<Map<String, Catalogue>>(emptyMap())
    val catalogues: StateFlow<Map<String, Catalogue>> = _catalogues.asStateFlow()

    val copy: Copy get() = _bootstrap.value?.copy?.let(::Copy) ?: Copy.Offline

    suspend fun refreshBootstrap(): Bootstrap = api.bootstrap().also {
        _bootstrap.value = it
        write(KEY_BOOT, Bootstrap.serializer(), it)
    }

    /** The last catalogue for [cityId], from memory or the phone; null if this city was never loaded. */
    fun catalogue(cityId: String): Catalogue? = _catalogues.value[cityId]
        ?: read(KEY_CATALOGUE + cityId, Catalogue.serializer())?.also { found -> _catalogues.update { it + (cityId to found) } }

    suspend fun refreshCatalogue(cityId: String): Catalogue = api.catalogue(cityId).also { fresh ->
        _catalogues.update { it + (cityId to fresh) }
        write(KEY_CATALOGUE + cityId, Catalogue.serializer(), fresh)
    }

    fun service(cityId: String, serviceId: String): StoreService? = catalogue(cityId)?.get(serviceId)

    /** Absolute address of a server picture. */
    fun image(path: String?): String? = api.imageUrl(path)

    private fun <T> read(key: String, serializer: KSerializer<T>): T? =
        store.getString(key)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    private fun <T> write(key: String, serializer: KSerializer<T>, value: T) =
        store.putString(key, json.encodeToString(serializer, value))

    private companion object {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        const val KEY_BOOT = "bootstrap"
        const val KEY_CATALOGUE = "catalogue."
    }
}

/**
 * The tasks the customer has picked, with a length each, kept on the phone until they book. Which lengths
 * a task has comes from the server's catalogue; the cart only moves between them.
 */
class Cart(private val store: KeyValueStore) {
    private val serializer = ListSerializer(CartItem.serializer())
    private val _items = MutableStateFlow(
        store.getString(KEY)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty(),
    )
    val items: StateFlow<List<CartItem>> = _items.asStateFlow()

    fun minutes(serviceId: String): Int? = _items.value.firstOrNull { it.serviceId == serviceId }?.minutes

    fun contains(serviceId: String) = minutes(serviceId) != null

    /** Puts [service] in the cart at [minutes] (its default when not given), or changes its length. */
    fun put(service: StoreService, minutes: Int = service.defaultMinutes) = set { list ->
        val item = CartItem(service.id, minutes)
        if (list.any { it.serviceId == service.id }) list.map { if (it.serviceId == service.id) item else it } else list + item
    }

    /** The next longer length, if the service has one. */
    fun longer(service: StoreService) {
        val now = minutes(service.id) ?: return put(service)
        service.durations.map { it.minutes }.sorted().firstOrNull { it > now }?.let { put(service, it) }
    }

    /** The next shorter length; at the shortest, out of the cart. */
    fun shorter(service: StoreService) {
        val now = minutes(service.id) ?: return
        val shorter = service.durations.map { it.minutes }.sorted().lastOrNull { it < now }
        if (shorter != null) put(service, shorter) else remove(service.id)
    }

    fun canLengthen(service: StoreService): Boolean {
        val now = minutes(service.id) ?: return true
        return service.durations.any { it.minutes > now }
    }

    fun remove(serviceId: String) = set { list -> list.filterNot { it.serviceId == serviceId } }

    fun clear() = set { emptyList() }

    fun replace(items: List<CartItem>) = set { items }

    private fun set(change: (List<CartItem>) -> List<CartItem>) {
        val next = change(_items.value)
        _items.value = next
        store.putString(KEY, json.encodeToString(serializer, next))
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        const val KEY = "cart"
    }
}
