package com.maidondemand.builtin

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * The built-in backend's words, catalogue, help and photos are a snapshot of the maid-booking server's, copied at
 * build time by `:builtin:syncServerContent`. One source of truth: when ../maid-booking is next to this project the
 * snapshot must match it file for file (run any build, or that task, to bring it up to date). Without it, the
 * committed snapshot is used as it is.
 */
class ContentSnapshotTest {
    // Tests run in the module's folder: builtin/.
    private val snapshot = File("src/commonMain/composeResources/files")
    private val server = File("../../maid-booking/src/main/resources")

    @Test
    fun theSnapshotIsTheServersContent() {
        if (!server.isDirectory) return // No server next to us: the committed snapshot stands.
        val pairs = listOf("catalogue.json", "help.json", "copy/customer.en.json").map {
            File(server, "content/$it") to File(snapshot, "content/$it")
        }
        val photos = File(server, "static/media").listFiles().orEmpty().filter { it.isFile }
        (pairs + photos.map { it to File(snapshot, "media/${it.name}") }).forEach { (theirs, ours) ->
            assertTrue(ours.isFile, "${ours.path} is missing: run ./gradlew :builtin:syncServerContent")
            assertTrue(theirs.readBytes().contentEquals(ours.readBytes()), "${ours.path} differs from the server's: run ./gradlew :builtin:syncServerContent")
        }
        val extra = File(snapshot, "media").listFiles().orEmpty().map { it.name }.toSet() - photos.map { it.name }.toSet()
        assertEquals(emptySet(), extra, "photos the server no longer has")
    }

    @Test
    fun everyWordTheBuiltInBackendSaysIsInTheWordList() {
        val words = Json.parseToJsonElement(File(snapshot, "content/copy/customer.en.json").readText()).jsonObject.keys
        val said = File("src/commonMain/kotlin").walk().filter { it.extension == "kt" }
            .flatMap { file -> SAY.findAll(file.readText()).map { it.groupValues[1] } }
            .filterNot { '$' in it } // built at run time: checked by the tests that use them
            .toSortedSet()
        assertTrue(said.size > 50, "found the keys")
        assertEquals(emptyList(), said.filterNot { it in words })
    }

    @Test
    fun everyPhotoTheContentNamesIsInTheSnapshot() {
        val text = listOf("catalogue.json", "help.json").joinToString { File(snapshot, "content/$it").readText() }
        val named = Regex("\"/media/([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(named.isNotEmpty())
        assertEquals(emptyList(), named.filterNot { File(snapshot, "media/$it").isFile })
    }

    private companion object {
        val SAY = Regex("""say\(\s*"([^"]+)"""")
    }
}
