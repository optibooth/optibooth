package de.optibooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** What Google Play reads from the manifest: who may install the app, and what the owner has to declare. */
class ManifestTest {

    private val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement

    private fun elements(tag: String) = root.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    @Test
    fun noHardwareKeepsTheAppFromBeingInstalled() {
        val optional = elements("uses-feature").filter { it.getAttribute("android:required") == "false" }.map { it.getAttribute("android:name") }.toSet()
        val implied = setOf("android.hardware.camera", "android.hardware.camera.autofocus", "android.hardware.wifi", "android.hardware.usb.host")
        assertEquals(
            "These come as required with the permissions: without <uses-feature ... android:required=\"false\"> Google Play hides " +
                "the app from devices that lack them, e.g. tablets with a front camera only",
            emptySet<String>(), implied - optional
        )
    }

    @Test
    fun theLocationIsNotAskedFor() {
        val location = elements("uses-permission").map { it.getAttribute("android:name") }.filter { "LOCATION" in it }
        assertTrue("$location: from 2027 Google Play wants a declaration for the location, and the app does not need it", location.isEmpty())
    }
}
