package uk.gov.defra.trade.imports.addressbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.assertRefusalLogged;

import java.util.Map;
import org.junit.jupiter.api.Test;
import uk.gov.defra.trade.imports.addressbook.address.AddressService;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;

class OrganisationScopeTest {

  @Test
  void authorise_allowsAMatchingOrganisation() {
    assertThatNoException()
        .isThrownBy(
            () -> OrganisationScope.authorise(AddressService.ADDRESS, "abc", "org-1", "org-1"));
  }

  @Test
  void authorise_refusesAMismatchedOrganisationWithANotFoundThatLogsTheResourceAndThePathOrganisation() {
    NotFoundException refusal =
        catchThrowableOfType(
            NotFoundException.class,
            () -> OrganisationScope.authorise(AddressService.ADDRESS, "abc", "org-1", "org-2"));

    assertThat(refusal.detail()).isEqualTo("Address not found");
    assertThat(refusal.getMessage()).contains("org-1").contains("org-2");
    assertRefusalLogged(
        refusal,
        Map.of(
            LogFields.EVENT_REASON, "organisation-mismatch",
            LogFields.TENANT_MESSAGE,
                "resourceType address, addressId abc, pathOrganisationId org-1"));
  }
}
