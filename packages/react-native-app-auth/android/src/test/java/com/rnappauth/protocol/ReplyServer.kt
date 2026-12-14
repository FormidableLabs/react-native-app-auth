package com.rnappauth.protocol

import java.net.ServerSocket
import kotlin.concurrent.thread

/** A server that answers every request with [status] and [body]. */
internal class ReplyServer(private val status: Int, private val body: String) : AutoCloseable {
  private val socket = ServerSocket(0)
  val url = "http://127.0.0.1:${socket.localPort}/token"
  private val worker =
    thread(isDaemon = true) {
      try {
        while (true) {
          socket.accept().use { client ->
            val input = client.getInputStream().bufferedReader()
            var length = 0
            while (true) {
              val line = input.readLine() ?: break
              if (line.isEmpty()) break
              if (line.lowercase().startsWith("content-length:")) length = line.substringAfter(':').trim().toInt()
            }
            repeat(length) { input.read() }
            val bytes = body.toByteArray()
            client.getOutputStream().write(
              ("HTTP/1.1 $status Status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n").toByteArray() + bytes,
            )
          }
        }
      } catch (_: Exception) {
        // Closed.
      }
    }

  override fun close() {
    socket.close()
    worker.join(1000)
  }
}
