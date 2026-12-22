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

  private final ResourceKind kind;
  private final String resourceId;
  private final String pathOrganisationId;
  private final String reason;

  private NotFoundException(
      String message,
      ResourceKind kind,
      @Nullable String resourceId,
      @Nullable String pathOrganisationId,
      @Nullable String reason) {
    super(message);
    this.kind = kind;
    this.resourceId = resourceId;
    this.pathOrganisationId = pathOrganisationId;
    this.reason = reason;
  }

  /**
   * An id with no resource of its kind that the caller's organisation may use.
   *
   * @param kind the kind of resource asked for
   * @param resourceId the requested id
   * @param callerOrganisationId the caller's organisation id
   * @return an exception whose message names the kind and both ids, logged with the reason {@code
   *     <type>-not-found}, the kind's type and the id under the kind's id name
   */
  public static NotFoundException notFound(
      ResourceKind kind, String resourceId, String callerOrganisationId) {
    return new NotFoundException(
        capitalised(kind.type())
            + " "
            + resourceId
            + " not found in organisation "
            + callerOrganisationId,
        kind,
        resourceId,
        null,
        kind.type() + "-not-found");
  }

  /**
   * A path organisation id that disagrees with the caller's organisation id.
   *
   * @param kind the kind of resource asked for
   * @param resourceId the id of the resource asked for, or null when the request scopes the
   *     organisation itself
   * @param pathOrganisationId the organisation id from the path
   * @param callerOrganisationId the caller's organisation id, from the identity header
   * @return the exception, its message naming both organisation ids and carrying the resource id,
   *     the kind and the path organisation id
   */
  public static NotFoundException organisationMismatch(
      ResourceKind kind,
      @Nullable String resourceId,
      String pathOrganisationId,
      String callerOrganisationId) {
    return new NotFoundException(
        "Organisation mismatch: path orgId "
            + pathOrganisationId
            + " is not the caller's organisation "
            + callerOrganisationId,
        kind,
        resourceId,
        pathOrganisationId,
        "organisation-mismatch");
  }

  /**
   * The text shown to the caller.
   *
   * @return the caller-facing detail of the refused resource's kind
   */
  public String detail() {
    return kind.notFoundDetail();
  }

  /**
   * Logs the refusal as "Resource not found" on the given line, with the reason when the refusal
   * has one and the resource and organisation it names.
   *
   * @param line the line to log, with the level, cause and other fields its caller sets
   */
  public void logRefusal(LoggingEventBuilder line) {
    LogFields.withTenantMessage(
            LogFields.withReason(line, reason),
            NamedValuesText.of(
                "resourceType",
                kind.type(),
                kind.idName(),
                resourceId,
                "pathOrganisationId",
                pathOrganisationId))
        .log("Resource not found");
  }

  private static String capitalised(String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }
}
