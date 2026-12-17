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
  private final String resourceIdName;
  private final String resourceId;
  private final String pathOrganisationId;
  private final String reason;

  private NotFoundException(
      String detail,
      String message,
      String resourceType,
      @Nullable String resourceIdName,
      @Nullable String resourceId,
      @Nullable String pathOrganisationId,
      @Nullable String reason) {
    super(message);
    this.detail = detail;
    this.resourceType = resourceType;
    this.resourceIdName = resourceIdName;
    this.resourceId = resourceId;
    this.pathOrganisationId = pathOrganisationId;
    this.reason = reason;
  }

  /**
   * An address id with no address the caller's organisation may use.
   *
   * @param addressIdName the name the address id is logged under
   * @param addressId the requested address id
   * @param organisationId the caller's organisation id
   * @param detail the text shown to the caller
   * @return an exception whose message names both ids, with resource type {@code address} and the
   *     address id logged under {@code addressIdName}
   */
  public static NotFoundException addressNotFound(
      String addressIdName, String addressId, String organisationId, String detail) {
    return new NotFoundException(
        detail,
        "Address " + addressId + " not found in organisation " + organisationId,
        "address",
        addressIdName,
        addressId,
        null,
        null);
  }

  /**
   * A transporter id with no transporter the caller's organisation may use.
   *
   * @param transporterIdName the name the transporter id is logged under
   * @param transporterId the requested transporter id
   * @param organisationId the caller's organisation id
   * @param detail the text shown to the caller
   * @return an exception whose message names both ids, with resource type {@code transporter} and
   *     the transporter id logged under {@code transporterIdName}
   */
  public static NotFoundException transporterNotFound(
      String transporterIdName, String transporterId, String organisationId, String detail) {
    return new NotFoundException(
        detail,
        "Transporter " + transporterId + " not found in organisation " + organisationId,
        "transporter",
        transporterIdName,
        transporterId,
        null,
        null);
  }

  /**
   * A path organisation id that disagrees with the caller's organisation id.
   *
   * @param resourceType the type of resource asked for
   * @param resourceIdName the name the resource id is logged under, or null when there is no
   *     resource id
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
      @Nullable String resourceIdName,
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
        resourceIdName,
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
                resourceIdName,
                resourceId,
                "pathOrganisationId",
                pathOrganisationId))
        .log("Resource not found");
  }
}
