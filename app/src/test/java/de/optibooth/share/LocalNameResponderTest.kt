package de.optibooth.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class LocalNameResponderTest {
    private val name = "optibooth.local"
    private val address = InetAddress.getByName("192.168.1.5") as Inet4Address

    /** A question as a resolver sends it: id 7, one question. */
    private fun question(asked: String, type: Int): ByteArray =
        byteArrayOf(0, 7, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
            asked.split('.').fold(ByteArray(0)) { out, l -> out + l.length.toByte() + l.toByteArray() } + byteArrayOf(0, 0, type.toByte(), 0, 1)

    @Test
    fun onlyQuestionsForTheOwnNameAreAnswered() {
        val own = question("OptiBooth.local", Mdns.TYPE_A)
        assertEquals("names ignore case", 7, Mdns.questionFor(own, own.size, name)?.id)
        val other = question("printer.local", Mdns.TYPE_A)
        assertNull(Mdns.questionFor(other, other.size, name))
        val answer = Mdns.answer(name, address, Mdns.TYPE_A)
        assertNull("answers are no questions", Mdns.questionFor(answer, answer.size, name))
    }

    @Test
    fun answersCarryTheAddress() {
        val multicast = Mdns.answer(name, address, Mdns.TYPE_A)
        assertEquals(address, Mdns.addressIn(multicast, multicast.size, name))
        val asked = question(name, Mdns.TYPE_A)
        val legacy = Mdns.legacyAnswer(name, address, Mdns.questionFor(asked, asked.size, name)!!)
        assertEquals("id of the question", 7, legacy[1].toInt())
        assertEquals("Android drops answers that do not repeat the question", 1, legacy[5].toInt())
        assertEquals(address, Mdns.addressIn(legacy, legacy.size, name))
    }

    @Test
    fun brokenPacketsAreIgnored() {
        val asked = question(name, Mdns.TYPE_A)
        for (length in asked.indices) assertNull("cut at $length", Mdns.questionFor(asked, length, name))
        val loop = asked.copyOf().also { it[12] = 0xC0.toByte(); it[13] = 12 }
        assertNull("name that points to itself", Mdns.questionFor(loop, loop.size, name))
        assertNotNull(Mdns.questionFor(asked, asked.size, name))
        assertTrue(Mdns.query(name).size > 12)
    }
}
