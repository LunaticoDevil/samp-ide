package com.itsaky.androidide.acp

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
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

class AcpClientTest {

  @Test
  fun `initializes and accepts interleaved updates`() {
    val runner = FakeDuplexRunner()
    val updates = CopyOnWriteArrayList<AcpSessionUpdate>()
    val connection = client(runner).connect(request(), object : AcpClientListener {
      override fun onSessionUpdate(update: AcpSessionUpdate) {
        updates += update
      }
    })

    val initialized = connection.initialize()
    runner.awaitWrites(1)
    assertThat(runner.writes.single()).contains("\"method\":\"initialize\"")
    runner.stdout(
      "{\"jsonrpc\":\"2.0\",\"method\":\"session/update\",\"params\":{" +
        "\"sessionId\":\"ses_1\",\"update\":{\"sessionUpdate\":\"agent_message_chunk\"}}}\n" +
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"protocolVersion\":1," +
        "\"agentInfo\":{\"name\":\"OpenCode\",\"version\":\"1.17.8\"},\"authMethods\":[]}}\n"
    )

    assertThat(initialized.get(2, TimeUnit.SECONDS).name).isEqualTo("OpenCode")
    assertThat(updates).hasSize(1)
    connection.close()
  }

  @Test
  fun `responds to permission with offered allow once id`() {
    val runner = FakeDuplexRunner()
    val connection = client(runner).connect(request(), object : AcpClientListener {})
    connection.initialize()
    runner.awaitWrites(1)
    runner.stdout("{\"jsonrpc\":\"2.0\",\"id\":44,\"method\":\"session/request_permission\"," +
      "\"params\":{\"sessionId\":\"ses_1\",\"toolCall\":{\"toolCallId\":\"call_1\"}," +
      "\"options\":[{\"optionId\":\"yes-this-time\",\"name\":\"Allow\",\"kind\":\"allow_once\"}]}}\n")

    runner.awaitWrites(2)
    val response = JsonParser.parseString(runner.writes[1]).asJsonObject
    assertThat(response.get("id").asInt).isEqualTo(44)
    assertThat(response.getAsJsonObject("result").getAsJsonObject("outcome").get("optionId").asString)
      .isEqualTo("yes-this-time")
    connection.close()
  }

  @Test
  fun `preserves rpc errors`() {
    val runner = FakeDuplexRunner()
    val connection = client(runner).connect(request(), object : AcpClientListener {})
    val initialized = connection.initialize()
    runner.awaitWrites(1)
    runner.stdout("{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{" +
      "\"code\":-32602,\"message\":\"Invalid params\",\"data\":{\"field\":\"cwd\"}}}\n")

    val cause = runCatching { initialized.get(2, TimeUnit.SECONDS) }.exceptionOrNull()?.cause
    assertThat(cause).isInstanceOf(AcpRpcException::class.java)
    assertThat((cause as AcpRpcException).code).isEqualTo(-32602)
    connection.close()
  }

  @Test
  fun `rejects permissions arriving after cancellation`() {
    val runner = FakeDuplexRunner()
    val connection = client(runner).connect(request(), object : AcpClientListener {})
    connection.initialize()
    runner.awaitWrites(1)
    connection.cancelPrompt("ses_1")
    runner.awaitWrites(2)
    runner.stdout("{\"jsonrpc\":\"2.0\",\"id\":45,\"method\":\"session/request_permission\"," +
      "\"params\":{\"sessionId\":\"ses_1\",\"toolCall\":{\"toolCallId\":\"call_1\"}," +
      "\"options\":[{\"optionId\":\"allow\",\"name\":\"Allow\",\"kind\":\"allow_once\"}]}}\n")

    runner.awaitWrites(3)
    val outcome = JsonParser.parseString(runner.writes[2]).asJsonObject
      .getAsJsonObject("result").getAsJsonObject("outcome")
    assertThat(outcome.get("outcome").asString).isEqualTo("cancelled")
    assertThat(outcome.has("optionId")).isFalse()
    connection.close()
  }

  private fun client(runner: FakeDuplexRunner) = AcpClient(runner, requestTimeoutMillis = 2_000L)

  private fun request() = DuplexProcessRequest("opencode", listOf("acp"), File("/").absoluteFile)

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
          listener.onEvent(DuplexProcessEvent.Finished(
            operationId,
            ProcessTermination.CANCELLED
          ))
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
