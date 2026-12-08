package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MrjarProbeTest {

  @Test
  void loadsTheVersionedClassOnJava11AndUp() {
    assertEquals("java11", MrjarProbe.which(),
        "tests are running against the class directories, not the multi-release jar, "
            + "so the META-INF/versions/11 classes never execute");
  }
}
