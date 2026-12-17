package uk.gov.defra.trade.imports.addressbook.exceptions;

import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.lang.Nullable;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;

/**
 * A record the caller may not see: an unknown id, another organisation's id, or a path {@code
 * orgId} that disagrees with the caller's organisation. The caller sees only {@link #detail()};
 * the message names the case and its ids.
 */
public class NotFoundException extends RuntimeException {

  private final String detail;
  private final String resourceType;
  private final String resourceId;
  private final String pathOrganisationId;
  private final String reason;

  private NotFoundException(
      String detail,
      String message,
      String resourceType,
      @Nullable String resourceId,
      @Nullable String pathOrganisationId,
      @Nullable String reason) {
    super(message);
    this.detail = detail;
    this.resourceType = resourceType;
    this.resourceId = resourceId;
    this.pathOrganisationId = pathOrganisationId;
    this.reason = reason;
  }

  /**
   * An address id with no address the caller's organisation may use.
   *
   * @param addressId the requested address id
   * @param organisationId the caller's organisation id
   * @return an exception whose message names both ids, with resource type {@code address} and the
   *     address id as its resource id
   */
  public static NotFoundException addressNotFound(String addressId, String organisationId) {
    return new NotFoundException(
        "Address not found",
        "Address " + addressId + " not found in organisation " + organisationId,
        "address",
        addressId,
        null,
        null);
  }

  /**
   * A transporter id with no transporter the caller's organisation may use.
   *
   * @param transporterId the requested transporter id
   * @param organisationId the caller's organisation id
   * @return an exception whose message names both ids, with resource type {@code transporter} and
   *     the transporter id as its resource id
   */
  public static NotFoundException transporterNotFound(String transporterId, String organisationId) {
    return new NotFoundException(
        "Transporter not found",
        "Transporter " + transporterId + " not found in organisation " + organisationId,
        "transporter",
        transporterId,
        null,
        null);
  }

  /**
   * A path organisation id that disagrees with the caller's organisation id.
   *
   * @param resourceType the type of resource asked for
   * @param resourceId the id of the resource asked for, or null when the request scopes the
   *     organisation itself
   * @param pathOrganisationId the organisation id from the path
   * @param callerOrganisationId the caller's organisation id, from the identity header
   * @param detail the text shown to the caller
   * @return the exception, its message naming both organisation ids and carrying the resource id,
   *     the resource type and the path organisation id
   */
  public static NotFoundException organisationMismatch(
      String resourceType,
      @Nullable String resourceId,
      String pathOrganisationId,
      String callerOrganisationId,
      String detail) {
    return new NotFoundException(
        detail,
        "Organisation mismatch: path orgId "
            + pathOrganisationId
            + " is not the caller's organisation "
            + callerOrganisationId,
        resourceType,
        resourceId,
        pathOrganisationId,
        "organisation-mismatch");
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
   * The type of resource asked for.
   *
   * @return the type of resource asked for
   */
  public String resourceType() {
    return resourceType;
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
   * The organisation id the path named.
   *
   * @return the path organisation id, or null unless it disagreed with the caller's
   */
  @Nullable
  public String pathOrganisationId() {
    return pathOrganisationId;
  }

  /**
   * Logs the refusal as "Resource not found" on the given line, with the reason when the refusal
   * has one and the resource and organisation it names.
   *
   * @param line the line to log, with the level, cause and other fields its caller sets
   */
  public void logRefusal(LoggingEventBuilder line) {
    LoggingEventBuilder reasoned =
        reason == null ? line : line.addKeyValue(LogFields.EVENT_REASON, reason);
    LogFields.withTenantMessage(
            reasoned,
            NamedValuesText.of(
                "resourceType",
                resourceType,
                "resourceId",
                resourceId,
                "pathOrganisationId",
                pathOrganisationId))
        .log("Resource not found");
  }
}
