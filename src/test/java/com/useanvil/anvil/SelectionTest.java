package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.graphql.Mutations;
import com.useanvil.anvil.graphql.Queries;
import com.useanvil.anvil.graphql.Selection;
import org.junit.jupiter.api.Test;

class SelectionTest {

  @Test
  void addsTheBracesWhenTheyAreMissing() {
    // A response query reads naturally either way; without the braces the document would be
    // spliced together as bare text and the API would reject the whole thing
    assertEquals("{ eid name }", Selection.of("eid name", "{ fallback }"));
    assertEquals("{ eid name }", Selection.of("  eid name  ", "{ fallback }"));
  }

  @Test
  void keepsASelectionThatAlreadyHasThem() {
    assertEquals("{\n  eid\n}", Selection.of("{\n  eid\n}", "{ fallback }"));
    assertEquals("{ eid }", Selection.of("  { eid }  ", "{ fallback }"));
  }

  @Test
  void fallsBackWhenNothingWasAskedFor() {
    assertEquals("{ fallback }", Selection.of(null, "{ fallback }"));
    assertEquals("{ fallback }", Selection.of("   ", "{ fallback }"));
  }

  @Test
  void everyOperationTakesABareSelection() {
    assertTrue(Mutations.createEtchPacket("eid").contains(") { eid }"));
    assertTrue(Mutations.forgeSubmit("eid").contains(") { eid }"));
    assertTrue(Queries.etchPacket("eid").contains(") { eid }"));
    assertTrue(Queries.currentUser("eid").contains("currentUser { eid }"));
  }

  @Test
  void everyOperationDefaultsToItsOwnSelection() {
    assertTrue(Mutations.createEtchPacket(null).contains(Mutations.CREATE_ETCH_PACKET_RESPONSE_QUERY));
    assertTrue(Mutations.forgeSubmit(null).contains(Mutations.FORGE_SUBMIT_RESPONSE_QUERY));
    assertTrue(Queries.etchPacket(null).contains(Queries.ETCH_PACKET_RESPONSE_QUERY));
    assertTrue(Queries.currentUser(null).contains(Queries.CURRENT_USER_RESPONSE_QUERY));
  }
}
