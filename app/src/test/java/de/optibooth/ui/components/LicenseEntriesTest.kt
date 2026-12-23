package de.optibooth.ui.components

import com.mikepenz.aboutlibraries.Libs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Plain JVM: the AboutLibraries parser runs on org.json (real implementation as test dependency). */
class LicenseEntriesTest {

    @Test
    fun generatedNoticesShipWithTheApp() {
        // Written by the AboutLibraries Android plugin before resources merge (R.raw.aboutlibraries).
        val file = File("build/generated/aboutLibraries/debug/res/raw/aboutlibraries.json")
        assertTrue(
            "${file.absolutePath} missing: is the AboutLibraries Android plugin still applied in app/build.gradle.kts?",
            file.isFile
        )
        val json = file.readText()
        val entries = licenseEntries(Libs.Builder().withJson(json).build())
        assertTrue(
            "R.raw.aboutlibraries lists no libraries: is the AboutLibraries Android plugin still applied in app/build.gradle.kts?",
            entries.size > 50
        )
        val copyleft = entries.filter { e -> listOf("GPL", "General Public").any { it in e.licenseNames } && "Lesser" !in e.licenseNames }
        assertTrue("Copyleft dependency shipped: ${copyleft.map { it.id }}. Replace it or get a license review first.", copyleft.isEmpty())
    }

    @Test
    fun spdxTemplateMarkupIsStripped() {
        val raw = "Copyright (c) <<var;name=copyright;original= <year> <owner>;match=.+>> All rights reserved.\n" +
            "<<beginOptional>>Redistribution<<endOptional>> is permitted."
        assertEquals(
            "Copyright (c)  <year> <owner> All rights reserved.\nRedistribution is permitted.",
            cleanSpdxTemplate(raw)
        )
    }

    @Test
    fun entriesAreSortedAndCarryLicenseTextOrLink() {
        val json = """
            {"libraries":[
              {"uniqueId":"z:lib","artifactVersion":"2.0","name":"zeta","licenses":["MIT"]},
              {"uniqueId":"a:lib","artifactVersion":"1.0","name":"Alpha","licenses":["mlkit"]}
            ],
            "licenses":{
              "MIT":{"name":"MIT License","url":"https://spdx.org/licenses/MIT.html","content":"MIT text","hash":"MIT"},
              "mlkit":{"name":"ML Kit Terms of Service","url":"https://developers.google.com/ml-kit/terms","hash":"mlkit"}
            }}
        """.trimIndent()

        val entries = licenseEntries(Libs.Builder().withJson(json).build())

        assertEquals(listOf("Alpha", "zeta"), entries.map { it.name })
        val alpha = entries[0]
        assertNull("Proprietary terms ship without text; the dialog shows the link instead", alpha.licenseText)
        assertEquals("https://developers.google.com/ml-kit/terms", alpha.licenseUrl)
        assertEquals("MIT text", entries[1].licenseText)
        assertEquals("MIT License", entries[1].licenseNames)
    }
}
