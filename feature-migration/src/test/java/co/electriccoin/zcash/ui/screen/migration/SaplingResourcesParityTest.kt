package co.electriccoin.zcash.ui.screen.migration

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Sapling migration strings carry the same files, keys and format placeholders in English and Spanish. The files
 * are read relative to the module directory, which is the unit tests' working directory.
 */
class SaplingResourcesParityTest {
    private val english = files("values")

    private val spanish = files("values-es")

    @Test
    fun bothLanguagesCarryTheSameFilesAndKeys() {
        assertTrue(english.isNotEmpty())
        assertEquals(english.keys, spanish.keys)
        english.forEach { (file, strings) ->
            assertTrue(strings.isNotEmpty(), "$file holds no strings")
            assertEquals(strings.keys, spanish.getValue(file).keys, file)
        }
    }

    @Test
    fun everyTranslationKeepsThePlaceholdersAndIsNotBlank() {
        english.forEach { (file, strings) ->
            strings.forEach { (key, value) ->
                val translation = spanish.getValue(file).getValue(key)
                assertTrue(value.isNotBlank() && translation.isNotBlank(), "$key is blank")
                assertEquals(placeholders(value), placeholders(translation), key)
            }
        }
    }

    private fun placeholders(value: String) =
        PLACEHOLDER
            .findAll(value)
            .map { it.value }
            .sorted()
            .toList()

    private fun files(folder: String): Map<String, Map<String, String>> =
        File("../ui-design-lib/src/main/res/ui/common/$folder")
            .listFiles { file -> file.name.startsWith("sapling_") }
            .orEmpty()
            .associate { file ->
                file.name to
                    STRING
                        .findAll(file.readText())
                        .associate { it.groupValues[1] to it.groupValues[2] }
            }

    private companion object {
        val STRING = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        val PLACEHOLDER = Regex("""%(\d+\$)?[sd]""")
    }
}
