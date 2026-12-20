package com.maidondemand.builtin

import com.maidondemand.builtin.resources.Res
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.store.Faq
import com.maidondemand.core.store.ServiceStep
import kotlin.math.roundToLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * The maid-booking server's content, as its own files have it (a snapshot in composeResources/files, refreshed from
 * the server by the `syncServerContent` build task): the catalogue, the help topics and the customer word list.
 */
internal class ServerContent(val catalogue: CatalogueFile, val help: HelpFile, val words: Words) {

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Reads the three files once per process: they never change while the app runs. */
        suspend fun load(): ServerContent = lock.withLock {
            loaded ?: read().also { loaded = it }
        }

        @OptIn(ExperimentalResourceApi::class)
        private suspend fun read(): ServerContent {
            val catalogue = json.decodeFromString(CatalogueFile.serializer(), text("files/content/catalogue.json"))
            val help = json.decodeFromString(HelpFile.serializer(), text("files/content/help.json"))
            val words = json.decodeFromString(JsonObject.serializer(), text("files/content/copy/customer.en.json"))
                .mapNotNull { (key, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { key to it } }
                .toMap()
            return ServerContent(catalogue, help, Words(words))
        }

        @OptIn(ExperimentalResourceApi::class)
        private suspend fun text(path: String): String = Res.readBytes(path).decodeToString()

        /**
         * Where a server picture such as `/media/task_mopping.jpg` is inside the app, as an address the image loader
         * opens like any other.
         */
        @OptIn(ExperimentalResourceApi::class)
        fun imageUri(path: String?): String? = path?.takeIf { it.startsWith("/media/") }
            ?.let { Res.getUri("files" + it) }

        private val lock = Mutex()
        private var loaded: ServerContent? = null
    }
}

/** `content/catalogue.json`: what customers can book, its prices per city, and the home screen's extra sections. */
@Serializable
internal data class CatalogueFile(
    val heroImage: String? = null,
    val defaultPriceFactor: Double = 1.0,
    val priceFactors: Map<String, Double> = emptyMap(),
    val skills: Map<String, SkillInfo> = emptyMap(),
    val sections: List<SectionFile> = emptyList(),
    val categories: List<CategoryFile> = emptyList(),
    val services: List<ServiceFile> = emptyList(),
) {
    private val byId by lazy { services.associateBy { it.id } }

    fun service(id: String): ServiceFile? = byId[id]

    /** A service's price in a city: its base price times the city's factor, to the whole rupee. */
    fun price(base: Int, cityId: String): Int =
        (base * (priceFactors[cityId.lowercase()] ?: defaultPriceFactor)).roundToLong().toInt()
}

@Serializable
internal data class SkillInfo(val name: String? = null, val image: String? = null)

@Serializable
internal data class SectionFile(val title: String, val subtitle: String? = null, val serviceIds: List<String> = emptyList())

@Serializable
internal data class CategoryFile(val id: String, val name: String)

@Serializable
internal data class DurationFile(val minutes: Int, val price: Int, val mrp: Int)

@Serializable
internal data class ServiceFile(
    val id: String,
    val name: String,
    val category: String = "",
    val skill: String = "CLEANING",
    val image: String? = null,
    val badge: String? = null,
    val rating: Double = 0.0,
    val ratingCount: Int = 0,
    val durations: List<DurationFile> = emptyList(),
    val defaultMinutes: Int = 30,
    val summary: String? = null,
    val included: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val steps: List<ServiceStep> = emptyList(),
    val faqs: List<Faq> = emptyList(),
    val pairsWith: List<String> = emptyList(),
    val hidden: Boolean = false,
) {
    /** The professional's skill this needs; an unknown one is cleaning, the most common. */
    val serviceType: ServiceType get() = ServiceType.entries.firstOrNull { it.name == skill } ?: ServiceType.CLEANING

    fun duration(minutes: Int): DurationFile? = durations.firstOrNull { it.minutes == minutes }
}

/** `content/help.json`: Help's questions and answers. */
@Serializable
internal data class HelpFile(val topics: List<HelpTopicFile> = emptyList())

@Serializable
internal data class HelpTopicFile(val id: String, val title: String, val questions: List<HelpQuestionFile> = emptyList())

@Serializable
internal data class HelpQuestionFile(val question: String, val answer: String)
