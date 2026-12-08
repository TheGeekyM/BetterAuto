package com.simoneluconi.betterauto.aap

import aap_protobuf.service.control.message.ControlMessageTypeOuterClass.ControlMessageType
import android.content.ContextWrapper
import com.simoneluconi.betterauto.projection.Projection
import com.simoneluconi.betterauto.transport.Transport
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File

class AapSessionRestartTest {
    private fun tls() = AapTls(listOf("phone_cert.pem", "phone_key.pem").map { File("src/main/assets", it).readText() })

    /** Reads what the head unit "sent", records what the phone writes back. */
    private class ScriptedTransport(private val incoming: ByteArray) : Transport {
        override val kind = "script"
        private var pos = 0
        val written = ByteArrayOutputStream()
        var closed = false

        override fun readFully(buf: ByteArray, off: Int, len: Int) {
            if (pos + len > incoming.size) throw EOFException()
            incoming.copyInto(buf, off, pos, pos + len)
            pos += len
        }

        override fun write(data: ByteArray, off: Int, len: Int) = written.write(data, off, len)
        override fun close() { closed = true }
    }

    private fun versionRequests(vararg minors: Int): ByteArray {
        val sink = ScriptedTransport(ByteArray(0))
        val codec = FrameCodec(sink, tls())
        for (minor in minors) {
            codec.write(AapMessage(Aap.CONTROL_CHANNEL, ControlMessageType.MESSAGE_VERSION_REQUEST_VALUE, byteArrayOf(0, 1, 0, minor.toByte()), encrypted = false))
        }
        return sink.written.toByteArray()
    }

    @Test
    fun aSecondVersionRequestHandsTheLinkToANewSession() {
        val link = ScriptedTransport(versionRequests(2, 7))
        val first = AapSession(link, tls(), Projection(ContextWrapper(null)))
        val restart = assertThrows(AapSession.HeadUnitRestarted::class.java) { first.run() }
        assertArrayEquals(byteArrayOf(0, 1, 0, 7), restart.versionRequest)

        first.closeForRestart()
        assertEquals(false, link.closed)

        // The new session answers the replayed request, then reads on from the same link (here: its end)
        val answered = link.written.size()
        val second = AapSession(link, tls(), Projection(ContextWrapper(null)), firstVersionRequest = restart.versionRequest)
        assertThrows(EOFException::class.java) { second.run() }
        assert(link.written.size() > answered) { "the new session sent no VERSION_RESPONSE" }
        second.close()
        assertEquals(true, link.closed)
    }
}
