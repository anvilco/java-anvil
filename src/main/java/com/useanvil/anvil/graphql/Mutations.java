package com.useanvil.anvil.graphql;

/**
 * The GraphQL mutations the client sends, and the fields each one selects by default.
 *
 * <p>These are node-anvil's {@code src/graphql/mutations}, variable names and default response
 * fields included, so the same call returns the same fields from any Anvil client. Pass your own
 * {@code responseQuery} to select different fields, or your own {@code mutation} to replace the
 * operation entirely.
 */
public final class Mutations {

  /** The fields {@code createEtchPacket} selects when no response query is given. */
  public static final String CREATE_ETCH_PACKET_RESPONSE_QUERY = "{\n"
      + "  eid\n"
      + "  name\n"
      + "  status\n"
      + "  isTest\n"
      + "  allowUpdates\n"
      + "  numberRemainingSigners\n"
      + "  detailsURL\n"
      + "  webhookURL\n"
      + "  completedAt\n"
      + "  archivedAt\n"
      + "  createdAt\n"
      + "  updatedAt\n"
      + "  documentGroup {\n"
      + "    eid\n"
      + "    status\n"
      + "    files\n"
      + "    signers {\n"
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

  /** The fields {@code forgeSubmit} selects when no response query is given. */
  public static final String FORGE_SUBMIT_RESPONSE_QUERY = "{\n"
      + "  id\n"
      + "  eid\n"
      + "  status\n"
      + "  continueURL\n"
      + "  payloadValue\n"
      + "  currentStep\n"
      + "  completedAt\n"
      + "  createdAt\n"
      + "  updatedAt\n"
      + "  signer {\n"
      + "    name\n"
      + "    email\n"
      + "    status\n"
      + "    routingOrder\n"
      + "  }\n"
      + "  weldData {\n"
      + "    eid\n"
      + "    isTest\n"
      + "    isComplete\n"
      + "    agents\n"
      + "  }\n"
      + "}";

  private Mutations() {
  }

  /**
   * The {@code createEtchPacket} mutation.
   *
   * @param responseQuery the fields to select, with or without braces, or null for
   *     {@link #CREATE_ETCH_PACKET_RESPONSE_QUERY}
   * @return the mutation
   */
  public static String createEtchPacket(String responseQuery) {
    String selection = Selection.of(responseQuery, CREATE_ETCH_PACKET_RESPONSE_QUERY);
    return "\n"
        + "  mutation CreateEtchPacket(\n"
        + "    $name: String,\n"
        + "    $organizationEid: String,\n"
        + "    $files: [EtchFile!],\n"
        + "    $isDraft: Boolean,\n"
        + "    $isTest: Boolean,\n"
        + "    $signatureEmailSubject: String,\n"
        + "    $signatureEmailBody: String,\n"
        + "    $signatureProvider: String,\n"
        + "    $signaturePageOptions: JSON,\n"
        + "    $signers: [JSON!],\n"
        + "    $data: JSON,\n"
        + "    $webhookURL: String,\n"
        + "    $replyToName: String,\n"
        + "    $replyToEmail: String,\n"
        + "    $enableEmails: JSON,\n"
        + "    $createCastTemplatesFromUploads: Boolean,\n"
        + "    $duplicateCasts: Boolean,\n"
        + "    $mergePDFs: Boolean,\n"
        + "    $allowUpdates: Boolean\n"
        + "  ) {\n"
        + "    createEtchPacket(\n"
        + "      name: $name,\n"
        + "      organizationEid: $organizationEid,\n"
        + "      files: $files,\n"
        + "      isDraft: $isDraft,\n"
        + "      isTest: $isTest,\n"
        + "      signatureEmailSubject: $signatureEmailSubject,\n"
        + "      signatureEmailBody: $signatureEmailBody,\n"
        + "      signatureProvider: $signatureProvider,\n"
        + "      signaturePageOptions: $signaturePageOptions,\n"
        + "      signers: $signers,\n"
        + "      data: $data,\n"
        + "      webhookURL: $webhookURL,\n"
        + "      replyToName: $replyToName,\n"
        + "      replyToEmail: $replyToEmail,\n"
        + "      enableEmails: $enableEmails,\n"
        + "      createCastTemplatesFromUploads: $createCastTemplatesFromUploads,\n"
        + "      duplicateCasts: $duplicateCasts,\n"
        + "      mergePDFs: $mergePDFs,\n"
        + "      allowUpdates: $allowUpdates\n"
        + "    ) " + selection + "\n"
        + "  }";
  }

  /**
   * The {@code forgeSubmit} mutation, which fills in a webform.
   *
   * @param responseQuery the fields to select, with or without braces, or null for {@link #FORGE_SUBMIT_RESPONSE_QUERY}
   * @return the mutation
   */
  public static String forgeSubmit(String responseQuery) {
    String selection = Selection.of(responseQuery, FORGE_SUBMIT_RESPONSE_QUERY);
    return "\n"
        + "  mutation ForgeSubmit(\n"
        + "    $forgeEid: String!,\n"
        + "    $weldDataEid: String,\n"
        + "    $submissionEid: String,\n"
        + "    $payload: JSON!,\n"
        + "    $enforcePayloadValidOnCreate: Boolean,\n"
        + "    $currentStep: Int,\n"
        + "    $complete: Boolean,\n"
        + "    $isTest: Boolean,\n"
        + "    $timezone: String,\n"
        + "    $webhookURL: String,\n"
        + "    $groupArrayId: String,\n"
        + "    $groupArrayIndex: Int\n"
        + "  ) {\n"
        + "    forgeSubmit(\n"
        + "      forgeEid: $forgeEid,\n"
        + "      weldDataEid: $weldDataEid,\n"
        + "      submissionEid: $submissionEid,\n"
        + "      payload: $payload,\n"
        + "      enforcePayloadValidOnCreate: $enforcePayloadValidOnCreate,\n"
        + "      currentStep: $currentStep,\n"
        + "      complete: $complete,\n"
        + "      isTest: $isTest,\n"
        + "      timezone: $timezone,\n"
        + "      webhookURL: $webhookURL,\n"
        + "      groupArrayId: $groupArrayId,\n"
        + "      groupArrayIndex: $groupArrayIndex\n"
        + "    ) " + selection + "\n"
        + "  }";
  }

  /**
   * The {@code generateEtchSignURL} mutation, which returns the URL as a string rather than an
   * object, so it takes no response query.
   *
   * @return the mutation
   */
  public static String generateEtchSignUrl() {
    return "\n"
        + "  mutation GenerateEtchSignURL (\n"
        + "    $signerEid: String!,\n"
        + "    $clientUserId: String!,\n"
        + "  ) {\n"
        + "    generateEtchSignURL (\n"
        + "      signerEid: $signerEid,\n"
        + "      clientUserId: $clientUserId\n"
        + "    )\n"
        + "  }\n";
  }

  /**
   * The {@code removeWeldData} mutation, which deletes a webform submission and everything it
   * generated.
   *
   * @return the mutation
   */
  public static String removeWeldData() {
    return "\n"
        + "  mutation RemoveWeldData (\n"
        + "    $eid: String!,\n"
        + "  ) {\n"
        + "    removeWeldData (\n"
        + "      eid: $eid,\n"
        + "    )\n"
        + "  }";
  }
}
