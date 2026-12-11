package uk.gov.defra.trade.imports.addressbook.exceptions;

import org.springframework.lang.Nullable;

/**
 * A record the caller may not see: an unknown id, another organisation's id, or a path {@code
 * orgId} that disagrees with the caller's organisation. The caller sees only {@link #detail()};
 * the message names the case and its ids. The exception also carries the facts the not-found log
 * line is built from.
 */
public class NotFoundException extends RuntimeException {

  private final String detail;
  private final String resourceId;
  private final String resource;
  private final String pathOrganisation;

  private NotFoundException(
      String detail,
      String message,
      @Nullable String resourceId,
      @Nullable String resource,
      @Nullable String pathOrganisation) {
    super(message);
    this.detail = detail;
    this.resourceId = resourceId;
    this.resource = resource;
    this.pathOrganisation = pathOrganisation;
  }

  /**
   * An address id with no address the caller's organisation may use.
   *
   * @param addressId the requested address id
   * @param organisationId the caller's organisation id
   * @return the exception, its message naming both ids and its resource id the address id
   */
  public static NotFoundException addressNotFound(String addressId, String organisationId) {
    return new NotFoundException(
        "Address not found",
        "Address " + addressId + " not found in organisation " + organisationId,
        addressId,
        null,
        null);
  }

  /**
   * A transporter id with no transporter the caller's organisation may use.
   *
   * @param transporterId the requested transporter id
   * @param organisationId the caller's organisation id
   * @return the exception, its message naming both ids and its resource id the transporter id
   */
  public static NotFoundException transporterNotFound(String transporterId, String organisationId) {
    return new NotFoundException(
        "Transporter not found",
        "Transporter " + transporterId + " not found in organisation " + organisationId,
        transporterId,
        null,
        null);
  }

  /**
   * A path {@code orgId} that disagrees with the caller's organisation id.
   *
   * @param resourceId the id of the resource asked for, or null when the request scopes the
   *     organisation itself
   * @param resource the kind of resource asked for
   * @param orgId the organisation id from the path
   * @param organisationId the caller's organisation id, from the identity header
   * @param detail the text shown to the caller
   * @return the exception, its message naming both organisation ids and carrying the resource id,
   *     the resource kind and the path organisation id
   */
  public static NotFoundException organisationMismatch(
      @Nullable String resourceId,
      String resource,
      String orgId,
      String organisationId,
      String detail) {
    return new NotFoundException(
        detail,
        "Organisation mismatch: path orgId "
            + orgId
            + " is not the caller's organisation "
            + organisationId,
        resourceId,
        resource,
        orgId);
  }

  /**
   * The text shown to the caller.
   *
   * @return the caller-facing detail
   */
  public String detail() {
    return detail;
  }

  /**
   * The id of the resource asked for.
   *
   * @return the address, transporter or resource id, or null when there is none
   */
  @Nullable
  public String resourceId() {
    return resourceId;
  }

  /**
   * The kind of resource asked for.
   *
   * @return the kind, or null unless the path organisation disagreed with the caller's
   */
  @Nullable
  public String resource() {
    return resource;
  }

  /**
   * The organisation id the path named.
   *
   * @return the path organisation id, or null unless it disagreed with the caller's
   */
  @Nullable
  public String pathOrganisation() {
    return pathOrganisation;
  }
}
