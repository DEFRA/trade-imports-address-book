package uk.gov.defra.trade.imports.addressbook.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.assertRefusalLogged;

import java.util.Map;
import org.junit.jupiter.api.Test;
import uk.gov.defra.trade.imports.addressbook.address.AddressService;
import uk.gov.defra.trade.imports.addressbook.transporter.TransporterService;

class NotFoundExceptionTest {

  @Test
  void logRefusal_logsTheReasonAndTheResource_whenTheOrganisationMismatches() {
    NotFoundException refusal =
        NotFoundException.organisationMismatch(
            AddressService.ADDRESS, "addr-1", "org-path", "org-header");

    assertRefusalLogged(
        refusal,
        Map.of(
            "event.reason", "organisation-mismatch",
            "tenant.message",
                "resourceType address, addressId addr-1, pathOrganisationId org-path"));
  }

  @Test
  void notFound_namesTheKindAndBothIdsInItsMessageAndShowsTheKindsDetail() {
    NotFoundException refusal =
        NotFoundException.notFound(TransporterService.TRANSPORTER, "tr-1", "org-a");

    assertThat(refusal.getMessage()).isEqualTo("Transporter tr-1 not found in organisation org-a");
    assertThat(refusal.detail()).isEqualTo("Transporter not found");
  }
}
