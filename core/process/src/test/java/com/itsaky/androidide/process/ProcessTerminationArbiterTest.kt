package com.itsaky.androidide.process

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProcessTerminationArbiterTest {

  @Test
  fun `first terminal cause wins`() {
    val arbiter = ProcessTerminationArbiter()

    assertThat(arbiter.claim(ProcessTermination.CANCELLED)).isTrue()
    assertThat(arbiter.claim(ProcessTermination.TIMED_OUT)).isFalse()
    assertThat(arbiter.resolve(ProcessTermination.EXITED))
      .isEqualTo(ProcessTermination.CANCELLED)
  }

  @Test
  fun `natural exit wins before later cancellation`() {
    val arbiter = ProcessTerminationArbiter()

    assertThat(arbiter.resolve(ProcessTermination.EXITED)).isEqualTo(ProcessTermination.EXITED)
    assertThat(arbiter.claim(ProcessTermination.CANCELLED)).isFalse()
  }
}
