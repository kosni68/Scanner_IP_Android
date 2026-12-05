package io.github.kosni68.scannerip.core

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class BannerTest {
    private val loopback = Ipv4.parse("127.0.0.1")!!

    @Test
    fun readsTheSshBanner() = runBlocking {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { listener ->
            val server = thread(isDaemon = true) {
                runCatching {
                    listener.accept().use { client ->
                        client.getOutputStream().write("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13\r\n".encodeToByteArray())
                        client.getOutputStream().flush()
                        Thread.sleep(200)
                    }
                }
            }
            val banner = grabBanner(loopback, listener.localPort, 3000, kind = 22)
            assertEquals("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13", banner)
            assertEquals("Linux (Ubuntu)", osFromSoftware(banner!!))
            server.join(1000)
        }
    }

    @Test
    fun readsRtspServers() = runBlocking {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { listener ->
            val server = thread(isDaemon = true) {
                runCatching {
                    listener.accept().use { client ->
                        val request = ByteArray(512)
                        val n = client.getInputStream().read(request)
                        val answer = if (String(request, 0, n).startsWith("OPTIONS rtsp://")) {
                            "RTSP/1.0 200 OK\r\nCSeq: 1\r\nServer: Hikvision-Webs\r\nPublic: DESCRIBE\r\n\r\n"
                        } else {
                            "RTSP/1.0 400 Bad Request\r\n\r\n"
                        }
                        client.getOutputStream().write(answer.encodeToByteArray())
                        client.getOutputStream().flush()
                    }
                }
            }
            assertEquals("Hikvision-Webs", grabBanner(loopback, listener.localPort, 3000, kind = 554))
            server.join(1000)
        }
    }

    @Test
    fun parsesBanners() {
        assertEquals("(vsFTPd 3.0.3)", parseBanner(21, "220 (vsFTPd 3.0.3)\r\n".encodeToByteArray()))
        assertEquals("mail.local ESMTP Postfix (Debian/GNU)", parseBanner(25, "220 mail.local ESMTP Postfix (Debian/GNU)\r\n".encodeToByteArray()))
        assertEquals("Dovecot ready.", parseBanner(110, "+OK Dovecot ready.\r\n".encodeToByteArray()))
        assertEquals("Protocole RFB 3.8", parseBanner(5900, "RFB 003.008\n".encodeToByteArray()))
        val telnet = byteArrayOf(0xff.toByte(), 0xfd.toByte(), 0x18, 0xff.toByte(), 0xfb.toByte(), 0x01) +
            "\r\nBusyBox v1.31 login: ".encodeToByteArray()
        assertEquals("BusyBox v1.31 login:", parseBanner(23, telnet))
        assertNull(parseBanner(22, byteArrayOf(0x01, 0x02, 0x03)))
        assertNull(parseBanner(554, "HTTP/1.1 400 Bad Request\r\n\r\n".encodeToByteArray()))
    }

    @Test
    fun readsMysqlVersions() {
        fun handshake(version: String) =
            byteArrayOf(0x4a, 0, 0, 0, 0x0a) + version.encodeToByteArray() + byteArrayOf(0, 1, 2, 3)
        assertEquals("MySQL 8.0.36", mysqlVersion(handshake("8.0.36")))
        assertEquals("MariaDB 10.11.6", mysqlVersion(handshake("5.5.5-10.11.6-MariaDB-0+deb12u1")))
        assertEquals("MySQL (connexion refusée à ce téléphone)", mysqlVersion(byteArrayOf(0x40, 0, 0, 0, 0xff.toByte(), 0x6a, 0x04)))
        assertNull(mysqlVersion(byteArrayOf(1, 2)))
    }
}
