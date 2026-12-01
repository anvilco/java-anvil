package com.useanvil.anvil.graphql;

/**
 * The GraphQL queries the client sends, and the fields each one selects by default.
 *
 * <p>These are node-anvil's {@code src/graphql/queries}, variable names and default response
 * fields included, so the same call returns the same fields from any Anvil client.
 */
public final class Queries {

  /** The fields {@code currentUser} selects when no response query is given. */
  public static final String CURRENT_USER_RESPONSE_QUERY = "{\n"
      + "  eid\n"
      + "  name\n"
      + "  email\n"
      + "  role\n"
      + "  organizations {\n"
      + "    eid\n"
      + "    name\n"
      + "    slug\n"
      + "  }\n"
      + "}";

  /** The fields {@code etchPacket} selects when no response query is given. */
  public static final String ETCH_PACKET_RESPONSE_QUERY = "{\n"
      + "  id\n"
      + "  eid\n"
      + "  name\n"
      + "  status\n"
      + "  isTest\n"
      + "  numberRemainingSigners\n"
      + "  webhookURL\n"
      + "  detailsURL\n"
      + "  completedAt\n"
      + "  archivedAt\n"
      + "  createdAt\n"
      + "  updatedAt\n"
      + "  documentGroup {\n"
      + "    eid\n"
      + "    status\n"
      + "    files\n"
      + "    signers {\n"
      + "      id\n"
      + "      eid\n"
      + "      aliasId\n"
      + "      routingOrder\n"
      + "      name\n"
      + "      email\n"
      + "      status\n"
      + "      signActionType\n"
      + "    }\n"
      + "  }\n"
      + "}";

  private Queries() {
  }

  /**
   * The {@code currentUser} query: who the API key or access token belongs to, and their
   * organizations.
   *
   * @param responseQuery the fields to select, with or without braces, or null for {@link #CURRENT_USER_RESPONSE_QUERY}
   * @return the query
   */
  public static String currentUser(String responseQuery) {
    String selection = Selection.of(responseQuery, CURRENT_USER_RESPONSE_QUERY);
    return "\n"
        + "  query CurrentUser {\n"
        + "    currentUser " + selection + "\n"
        + "  }\n";
  }

  /**
   * The {@code etchPacket} query.
   *
   * @param responseQuery the fields to select, with or without braces, or null for {@link #ETCH_PACKET_RESPONSE_QUERY}
   * @return the query
   */
  public static String etchPacket(String responseQuery) {
    String selection = Selection.of(responseQuery, ETCH_PACKET_RESPONSE_QUERY);
    return "\n"
        + "  query EtchPacket (\n"
        + "    $eid: String!,\n"
        + "  ) {\n"
        + "    etchPacket (\n"
        + "      eid: $eid,\n"
        + "    ) " + selection + "\n"
        + "  }\n";
  }
}
