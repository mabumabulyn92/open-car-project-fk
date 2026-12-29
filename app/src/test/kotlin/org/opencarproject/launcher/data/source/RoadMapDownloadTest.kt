package org.opencarproject.launcher.data.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/** The saved map survives whatever the network does. */
class RoadMapDownloadTest {

    @get:Rule val folder = TemporaryFolder()

    private fun map(day: Int, records: Int = 30_000): ByteArray =
        ByteBuffer.allocate(28 + records * 6).order(ByteOrder.LITTLE_ENDIAN)
            .put("OCPR".toByteArray()).putInt(1).putInt(day).putInt(1).putInt(records).putInt(700_000).putInt(0).array()

    /** Answers one request with [body], cutting the connection after [sent] bytes of it. */
    private fun serve(body: ByteArray, status: String = "200 OK", sent: Int = body.size, block: (String) -> Unit) {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val answering = thread {
                runCatching {
                    server.accept().use { socket ->
                        val request = socket.getInputStream().bufferedReader()
                        while (request.readLine().isNotEmpty()) Unit
                        socket.getOutputStream().run {
                            write("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            write(body, 0, sent)
                            flush()
                        }
                    }
                }
            }
            block("http://localhost:${server.localPort}/MX.roads")
            answering.join(5_000)
        }
    }

    private fun download(url: String, target: File, day: Int) = runBlocking { RoadMapSource.download(url, target, day) }

    @Test
    fun anotherMapReplacesTheSavedOne() {
        val target = File(folder.root, "MX.roads").apply { writeBytes(map(100)) }
        serve(map(130)) { assertTrue(download(it, target, 100)) }
        assertEquals(130, RoadMapSource.open(target)?.epochDay)
        serve(map(120)) { assertTrue(download(it, target, 130)) } // a bad one was withdrawn
        assertEquals(120, RoadMapSource.open(target)?.epochDay)
        assertEquals(listOf("MX.roads"), folder.root.list()?.toList())
    }

    @Test
    fun theSameMapIsNotDownloadedAgain() {
        val saved = map(100)
        val target = File(folder.root, "MX.roads").apply { writeBytes(saved) }
        serve(map(100, records = 10)) { assertFalse(download(it, target, 100)) }
        assertArrayEquals(saved, target.readBytes())
    }

    @Test
    fun aFailedDownloadKeepsTheSavedMap() {
        val saved = map(100)
        val target = File(folder.root, "MX.roads").apply { writeBytes(saved) }
        val newer = map(130)
        fun fails(body: ByteArray, status: String = "200 OK", sent: Int = body.size) = serve(body, status, sent) { url ->
            assertThrows(IOException::class.java) { download(url, target, 100) }
            assertArrayEquals(saved, target.readBytes())
            assertEquals(listOf("MX.roads"), folder.root.list()?.toList())
        }
        fails(newer, sent = newer.size / 2)
        fails(newer.copyOf(newer.size - 6)) // cut at the origin
        fails(newer + ByteArray(6))
        fails(newer, status = "404 Not Found")
        fails("<html>Sign in to the Wi-Fi</html>".toByteArray())
        assertThrows(IOException::class.java) { download("http://localhost:1/MX.roads", target, 100) } // offline
    }

    @Test
    fun withoutAFileThereIsNoMap() {
        assertNull(RoadMapSource.open(File(folder.root, "MX.roads")))
        assertNull(RoadMapSource.open(folder.newFile().apply { writeText("") }))
    }
}
