package uk.gov.defra.trade.imports.addressbook;

import org.springframework.lang.Nullable;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;

/** Confirms a path-scoped {@code orgId} matches the caller's trusted organisation header. */
public final class OrganisationScope {

  private OrganisationScope() {}

  /**
   * @param resourceType the type of resource being scoped, carried in the refusal's context
   * @param resourceIdName the name the resource id is logged under, such as {@code addressId}
   * @param resourceId the resource's own id, or null when the request scopes the organisation
   *     itself rather than one record (a list or a create)
   * @param pathOrganisationId the organisation scope from the request path
   * @param callerOrganisationId the caller's organisation id, from the identity header
   * @param detail the text shown to the caller when the two disagree
   * @throws NotFoundException if {@code pathOrganisationId} does not match {@code
   *     callerOrganisationId}
   */
  public static void authorise(
      String resourceType,
      String resourceIdName,
      @Nullable String resourceId,
      String pathOrganisationId,
      String callerOrganisationId,
      String detail) {
    if (!callerOrganisationId.equals(pathOrganisationId)) {
      throw NotFoundException.organisationMismatch(
          resourceType,
          resourceIdName,
          resourceId,
          pathOrganisationId,
          callerOrganisationId,
          detail);
    }
  }
}
