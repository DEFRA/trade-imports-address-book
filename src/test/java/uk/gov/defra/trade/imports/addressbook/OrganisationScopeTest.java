package uk.gov.defra.trade.imports.addressbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import org.junit.jupiter.api.Test;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;

class OrganisationScopeTest {

  private static final String NOT_FOUND_MESSAGE = "Address not found";

  @Test
  void authorise_allowsAMatchingOrganisation() {
    assertThatNoException()
        .isThrownBy(
            () ->
                OrganisationScope.authorise("address", "abc", "org-1", "org-1", NOT_FOUND_MESSAGE));
  }

  @Test
  void authorise_refusesAMismatchedOrganisationWithANotFoundCarryingTheResourceAndBothOrganisations() {
    assertThatExceptionOfType(NotFoundException.class)
        .isThrownBy(
            () -> OrganisationScope.authorise("address", "abc", "org-1", "org-2", NOT_FOUND_MESSAGE))
        .satisfies(
            refusal -> {
              assertThat(refusal.detail()).isEqualTo(NOT_FOUND_MESSAGE);
              assertThat(refusal.resourceId()).isEqualTo("abc");
              assertThat(refusal.resourceType()).isEqualTo("address");
              assertThat(refusal.pathOrganisationId()).isEqualTo("org-1");
              assertThat(refusal.getMessage())
                  .contains("org-1")
                  .contains("org-2");
            });
  }
}
