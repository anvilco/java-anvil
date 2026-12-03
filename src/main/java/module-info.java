/**
 * The Anvil API client.
 *
 * <p>Every package here is part of the published API. Anything this client needs but does not
 * intend a consumer to depend on is package-private rather than hidden by this descriptor, so
 * the two views of the library agree: what a module path cannot reach, a class path cannot
 * reach either.
 */
module com.useanvil.anvil {

  // Transitive, not a plain requires: Anvil.Builder.httpClient(HttpClient) takes a type from
  // this module, so a consumer reading that signature needs it too. A plain requires compiles
  // but warns, and the build treats warnings as errors.
  requires transitive java.net.http;

  exports com.useanvil.anvil;
  exports com.useanvil.anvil.errors;
  exports com.useanvil.anvil.graphql;
  exports com.useanvil.anvil.payloads;
  exports com.useanvil.anvil.types;
  // EtchPacket extends a generated class that lives here, so this is reachable from the public
  // API whether or not it is exported; exporting it is the honest description of that.
  exports com.useanvil.anvil.types.generated;
}
