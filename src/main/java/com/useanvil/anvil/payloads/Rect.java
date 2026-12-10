package com.useanvil.anvil.payloads;

import java.util.Map;

/**
 * Where a {@link SignatureField} sits on its page, in points from the top left.
 *
 * <p>Hand-written: the API documents it only inside an Etch file's {@code fields}, which its
 * OpenAPI spec types as free-form JSON, so there is nothing to generate it from.
 */
public final class Rect extends Payload<Rect> {

  /** Creates an empty rectangle. */
  public Rect() {
  }

  /**
   * Creates a rectangle holding the given fields.
   *
   * @param values the fields, by the API's name for each
   */
  public Rect(Map<String, Object> values) {
    super(values);
  }

  /**
   * Creates a rectangle.
   *
   * @param x points from the left edge of the page
   * @param y points from the top edge of the page
   * @param width the field's width in points
   * @param height the field's height in points
   */
  public Rect(double x, double y, double width, double height) {
    x(x).y(y).width(width).height(height);
  }

  /**
   * Points from the left edge of the page.
   *
   * @param value the offset
   * @return this payload
   */
  public Rect x(double value) {
    return put("x", value);
  }

  /**
   * Points from the top edge of the page.
   *
   * @param value the offset
   * @return this payload
   */
  public Rect y(double value) {
    return put("y", value);
  }

  /**
   * The field's width in points.
   *
   * @param value the width
   * @return this payload
   */
  public Rect width(double value) {
    return put("width", value);
  }

  /**
   * The field's height in points.
   *
   * @param value the height
   * @return this payload
   */
  public Rect height(double value) {
    return put("height", value);
  }
}
