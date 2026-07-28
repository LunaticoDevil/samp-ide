package com.itsaky.androidide.process

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BoundedTextBufferTest {

  @Test
  fun `keeps newest characters within capacity`() {
    val buffer = BoundedTextBuffer(5)
    buffer.append("abc")
    buffer.append("def")
    assertThat(buffer.toString()).isEqualTo("bcdef")
  }

  @Test
  fun `truncates a single oversized chunk`() {
    val buffer = BoundedTextBuffer(4)
    buffer.append("123456")
    assertThat(buffer.toString()).isEqualTo("3456")
  }
}
