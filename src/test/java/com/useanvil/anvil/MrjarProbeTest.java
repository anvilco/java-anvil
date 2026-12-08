package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Guards the multi-release wiring in both directions: a Java 8 runtime must get the base classes
 * and everything newer must get the ones under {@code META-INF/versions/11}.
 */
class MrjarProbeTest {

  /** The running JVM's major version. {@code Runtime.version()} is itself too new to use here. */
  private static int runtimeMajor() {
    String specification = System.getProperty("java.specification.version");
    return specification.startsWith("1.")
        ? Integer.parseInt(specification.substring(2))
        : Integer.parseInt(specification);
  }

  @Test
  void loadsTheClassBelongingToTheRuntime() {
    int major = runtimeMajor();
    String expected = major >= 11 ? "java11" : "base";

    assertEquals(expected, MrjarProbe.which(),
        "on Java " + major + " the jar should resolve the " + expected + " copy. Getting the base "
            + "copy on a newer JVM means the suite is running against the class directories rather "
            + "than the multi-release jar, so META-INF/versions/11 never executes");
  }
}
