package com.useanvil.anvil.payloads;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A field placed on a PDF uploaded or generated with an Etch packet, such as a signature box.
 *
 * <p>Put these in an {@link EtchFile}'s {@code fields}, then point a signer at one with an
 * {@link EtchSignerField}, whose {@code fieldId} is this field's {@link #id(String)}. A PDF
 * template set up in the dashboard already has its fields placed, so it needs none of this.
 *
 * <pre>{@code
 * new EtchFile()
 *     .id("uploadedPdf")
 *     .file(Anvil.prepareGraphQLFile(path))
 *     .addField(new SignatureField()
 *         .id("signature1")
 *         .type(SignatureField.TYPE_SIGNATURE)
 *         .pageNum(0)
 *         .rect(new Rect(400, 100, 150, 30)))
 * }</pre>
 *
 * <p>Hand-written: the API's OpenAPI spec types an Etch file's {@code fields} as free-form JSON,
 * so there is nothing to generate it from.
 */
public final class SignatureField extends Payload<SignatureField> {

  /** A place for the signer to sign. */
  public static final String TYPE_SIGNATURE = "signature";

  /** A place for the signer's initials. */
  public static final String TYPE_INITIAL = "initial";

  /** Filled in with the date the signer signed. */
  public static final String TYPE_SIGNATURE_DATE = "signatureDate";

  /** Filled in with the signer's name. */
  public static final String TYPE_SIGNER_NAME = "signerName";

  /** Filled in with the signer's email address. */
  public static final String TYPE_SIGNER_EMAIL = "signerEmail";

  /** The values the API documents for {@code type}. */
  public static final List<String> TYPE_VALUES = Collections.unmodifiableList(
      Arrays.asList(TYPE_SIGNATURE, TYPE_INITIAL, TYPE_SIGNATURE_DATE, TYPE_SIGNER_NAME, TYPE_SIGNER_EMAIL));

  /** The fields the API requires on a placed field. */
  public static final Set<String> REQUIRED = Collections.unmodifiableSet(
      new LinkedHashSet<>(Arrays.asList("id", "type", "pageNum", "rect")));

  /** Creates an empty field. */
  public SignatureField() {
  }

  /**
   * Creates a field holding the given values.
   *
   * @param values the fields, by the API's name for each
   */
  public SignatureField(Map<String, Object> values) {
    super(values);
  }

  @Override
  public Set<String> required() {
    return REQUIRED;
  }

  /**
   * Your own id for this field, which a signer's {@link EtchSignerField} refers to.
   *
   * @param value the id
   * @return this payload
   */
  public SignatureField id(String value) {
    return put("id", value);
  }

  /**
   * What the field collects. See {@link #TYPE_VALUES}.
   *
   * @param value the type
   * @return this payload
   */
  public SignatureField type(String value) {
    return put("type", value);
  }

  /**
   * The page the field is on, starting at 0.
   *
   * @param value the page number
   * @return this payload
   */
  public SignatureField pageNum(int value) {
    return put("pageNum", value);
  }

  /**
   * Where the field sits on its page.
   *
   * @param value the rectangle
   * @return this payload
   */
  public SignatureField rect(Rect value) {
    return put("rect", value);
  }

  /**
   * A label for the field, shown to the signer.
   *
   * @param value the name
   * @return this payload
   */
  public SignatureField name(String value) {
    return put("name", value);
  }
}
