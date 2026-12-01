// Prints every GraphQL operation the client sends, as JSON of operation name to
// document, for dev/check-graphql.mjs to validate against the schema that ships
// with @anvilco/types. Reading them from the client itself means what is
// validated is exactly what gets sent.
//
// Run through the Gradle task rather than directly: ./gradlew dumpOperations

import com.useanvil.anvil.Json;
import com.useanvil.anvil.graphql.Mutations;
import com.useanvil.anvil.graphql.Queries;
import java.util.LinkedHashMap;
import java.util.Map;

/** Prints the client's GraphQL operations, for dev/check-graphql.mjs. */
public final class DumpOperations {

  private DumpOperations() {
  }

  /**
   * Prints every operation as JSON.
   *
   * @param args ignored
   */
  public static void main(String[] args) {
    Map<String, Object> operations = new LinkedHashMap<>();
    operations.put("CreateEtchPacket", Mutations.createEtchPacket(null));
    operations.put("ForgeSubmit", Mutations.forgeSubmit(null));
    operations.put("GenerateEtchSignURL", Mutations.generateEtchSignUrl());
    operations.put("RemoveWeldData", Mutations.removeWeldData());
    operations.put("CurrentUser", Queries.currentUser(null));
    operations.put("EtchPacket", Queries.etchPacket(null));
    System.out.println(Json.write(operations));
  }
}
