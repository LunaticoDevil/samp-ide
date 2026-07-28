package com.itsaky.androidide.acp

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class JsonLineFramerTest {

  @Test
  fun `frames fragmented and coalesced messages`() {
    val frames = mutableListOf<String>()
    val framer = JsonLineFramer(100)

    framer.append("{\"id\":1}") { frames += it }
    framer.append("\n{\"id\":2}\r\n") { frames += it }

    assertThat(frames).containsExactly("{\"id\":1}", "{\"id\":2}").inOrder()
  }

  @Test
  fun `rejects an oversized unterminated frame`() {
    val framer = JsonLineFramer(4)

    assertThrows(IllegalArgumentException::class.java) {
      framer.append("12345") {}
    }
  }
}
