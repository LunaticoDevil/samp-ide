package com.itsaky.androidide.processrunner

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.process.ProcessResult
import com.itsaky.androidide.process.ProcessTermination
import org.junit.Test

class ProcessPanelStatusTest {

  @Test
  fun `reports successful exit`() {
    val result = ProcessResult("id", ProcessTermination.EXITED, exitCode = 0)
    assertThat(result.toPanelStatus()).isEqualTo("Concluido (codigo 0)")
  }

  @Test
  fun `keeps typed bootstrap message`() {
    val result = ProcessResult(
      "id",
      ProcessTermination.BOOTSTRAP_UNAVAILABLE,
      message = "Configure o ambiente"
    )
    assertThat(result.toPanelStatus()).isEqualTo("Configure o ambiente")
  }

  @Test
  fun `distinguishes cancellation and timeout`() {
    val cancelled = ProcessResult("a", ProcessTermination.CANCELLED)
    val timedOut = ProcessResult("b", ProcessTermination.TIMED_OUT)

    assertThat(cancelled.toPanelStatus()).isEqualTo("Cancelado")
    assertThat(timedOut.toPanelStatus()).isEqualTo("Tempo limite excedido")
  }
}
