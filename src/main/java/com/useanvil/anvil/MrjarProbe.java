package com.useanvil.anvil;

/**
 * Guards the multi-release jar wiring. This is the base copy, which only a Java 8 runtime
 * should ever see; {@code src/main/java11} holds the copy everything else gets.
 */
final class MrjarProbe {
  private MrjarProbe() {
  }

  static String which() {
    return "base";
  }
}
