package com.useanvil.anvil.graphql;

/**
 * The fields an operation selects, with the braces GraphQL needs around them.
 *
 * <p>A response query reads naturally either way, so both are accepted: {@code "eid name"} and
 * {@code "{ eid name }"} produce the same selection. Without this, the first one would be spliced
 * into the operation as bare text and the API would reject the whole document.
 */
// Package-private: normalising a response query is how Queries and Mutations build a
// document, not something a caller reaches for. Callers pass the query as a string.
final class Selection {

  private Selection() {
  }

  /**
   * A response query with its braces, whether or not it was given with them.
   *
   * @param responseQuery the fields to select, with or without braces
   * @param fallback the selection to use when none was given
   * @return the selection, braces included
   */
  public static String of(String responseQuery, String fallback) {
    if (responseQuery == null || responseQuery.trim().isEmpty()) {
      return fallback;
    }
    String trimmed = responseQuery.trim();
    if (trimmed.startsWith("{")) {
      // Already a selection set; keep its own formatting, which may be several lines
      return trimmed;
    }
    return "{ " + trimmed + " }";
  }
}
