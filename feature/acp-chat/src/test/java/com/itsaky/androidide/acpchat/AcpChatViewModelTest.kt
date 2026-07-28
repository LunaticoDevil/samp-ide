package com.itsaky.androidide.acpchat

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AcpChatViewModelTest {

  @Test
  fun `renders grouped roles and disables send while generating`() {
    val state = AcpChatSnapshot(
      cwd = "/project",
      status = "Gerando",
      ready = true,
      generating = true,
      messages = listOf(
        AcpChatMessage("u1", AcpChatRole.USER, "Ola"),
        AcpChatMessage("a1", AcpChatRole.AGENT, "Oi"),
        AcpChatMessage("t1", AcpChatRole.TOOL, "ls", "completed")
      )
    ).toUiState()

    assertThat(state.transcript).contains("Voce\nOla")
    assertThat(state.transcript).contains("Assistente\nOi")
    assertThat(state.transcript).contains("Ferramenta [completed]\nls")
    assertThat(state.canSend).isFalse()
  }
}
