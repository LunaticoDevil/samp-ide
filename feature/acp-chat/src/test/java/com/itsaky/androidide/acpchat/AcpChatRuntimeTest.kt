package com.itsaky.androidide.acpchat

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.acp.AcpClient
import com.itsaky.androidide.process.DuplexProcessConnection
import com.itsaky.androidide.process.DuplexProcessEvent
import com.itsaky.androidide.process.DuplexProcessListener
import com.itsaky.androidide.process.DuplexProcessRequest
import com.itsaky.androidide.process.DuplexProcessRunner
import com.itsaky.androidide.process.ProcessStream
import com.itsaky.androidide.process.ProcessTermination
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.Test

class AcpChatRuntimeTest {

  @Test
  fun `does not create a session until first message and groups chunks`() {
    val process = FakeDuplexRunner()
    val runtime = ProjectAcpChatRuntime(
      AcpClient(process, requestTimeoutMillis = 2_000L),
      File("/").absoluteFile
    )
    val states = CopyOnWriteArrayList<AcpChatSnapshot>()
    runtime.addListener { states += it }

    runtime.start()
    process.awaitWrites(1)
    assertThat(process.writes.single()).contains("\"method\":\"initialize\"")
    process.stdout("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{" +
      "\"protocolVersion\":1,\"agentInfo\":{\"name\":\"OpenCode\"},\"authMethods\":[]}}\n")
    await { states.lastOrNull()?.ready == true }
    assertThat(process.writes).hasSize(1)

    runtime.send("Ola")
    process.awaitWrites(2)
    assertThat(process.writes[1]).contains("\"method\":\"session/new\"")
    process.stdout("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"sessionId\":\"ses_1\"}}\n")
    process.awaitWrites(3)
    assertThat(process.writes[2]).contains("\"method\":\"session/prompt\"")
    process.stdout("{\"jsonrpc\":\"2.0\",\"method\":\"session/update\",\"params\":{" +
      "\"sessionId\":\"ses_1\",\"update\":{\"sessionUpdate\":\"agent_message_chunk\"," +
      "\"messageId\":\"msg_1\",\"content\":{\"type\":\"text\",\"text\":\"Oi\"}}}}\n" +
      "{\"jsonrpc\":\"2.0\",\"method\":\"session/update\",\"params\":{" +
      "\"sessionId\":\"ses_1\",\"update\":{\"sessionUpdate\":\"agent_message_chunk\"," +
      "\"messageId\":\"msg_1\",\"content\":{\"type\":\"text\",\"text\":\"!\"}}}}\n" +
      "{\"jsonrpc\":\"2.0\",\"id\":3,\"result\":{\"stopReason\":\"end_turn\"}}\n")

    await { states.lastOrNull()?.generating == false && states.lastOrNull()?.messages?.size == 2 }
    assertThat(states.last().messages.single { it.role == AcpChatRole.AGENT }.text).isEqualTo("Oi!")
    runtime.close()
  }

  private fun await(condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
    while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
    assertThat(condition()).isTrue()
  }

  private class FakeDuplexRunner : DuplexProcessRunner {
    val writes = CopyOnWriteArrayList<String>()
    private lateinit var listener: DuplexProcessListener

    override fun start(
      request: DuplexProcessRequest,
      listener: DuplexProcessListener
    ): DuplexProcessConnection {
      this.listener = listener
      listener.onEvent(DuplexProcessEvent.Started("fake"))
      return object : DuplexProcessConnection {
        override val operationId: String = "fake"

        override fun write(bytes: ByteArray) {
          writes += bytes.toString(Charsets.UTF_8)
        }

        override fun closeInput() = Unit

        override fun cancel() {
          listener.onEvent(DuplexProcessEvent.Finished("fake", ProcessTermination.CANCELLED))
        }
      }
    }

    fun stdout(text: String) {
      listener.onEvent(DuplexProcessEvent.Output("fake", ProcessStream.STDOUT, text))
    }

    fun awaitWrites(count: Int) {
      val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
      while (writes.size < count && System.nanoTime() < deadline) Thread.sleep(5)
      assertThat(writes).hasSize(count)
    }
  }
}
