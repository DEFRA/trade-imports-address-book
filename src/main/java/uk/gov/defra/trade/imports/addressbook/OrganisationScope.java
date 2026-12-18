package uk.gov.defra.trade.imports.addressbook;

import org.springframework.lang.Nullable;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;
import uk.gov.defra.trade.imports.addressbook.exceptions.ResourceKind;

/** Confirms a path-scoped {@code orgId} matches the caller's trusted organisation header. */
public final class OrganisationScope {

  private OrganisationScope() {}

  /**
   * @param kind the kind of resource being scoped, carried in the refusal's context
   * @param resourceId the resource's own id, or null when the request scopes the organisation
   *     itself rather than one record (a list or a create)
   * @param pathOrganisationId the organisation scope from the request path
   * @param callerOrganisationId the caller's organisation id, from the identity header
   * @throws NotFoundException if {@code pathOrganisationId} does not match {@code
   *     callerOrganisationId}
   */
  public static void authorise(
      ResourceKind kind,
      @Nullable String resourceId,
      String pathOrganisationId,
      String callerOrganisationId) {
    if (!callerOrganisationId.equals(pathOrganisationId)) {
      throw NotFoundException.organisationMismatch(
          kind, resourceId, pathOrganisationId, callerOrganisationId);
    }
  }
}
