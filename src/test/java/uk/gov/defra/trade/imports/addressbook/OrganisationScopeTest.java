package uk.gov.defra.trade.imports.addressbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs;

class OrganisationScopeTest {

  private static final Logger LOG = LoggerFactory.getLogger(OrganisationScopeTest.class);
  private static final String DETAIL = "Address not found";

  @Test
  void authorise_allowsAMatchingOrganisation() {
    assertThatNoException()
        .isThrownBy(
            () ->
                OrganisationScope.authorise(
                    "address", "addressId", "abc", "org-1", "org-1", DETAIL));
  }

  @Test
  void authorise_refusesAMismatchedOrganisationWithANotFoundThatLogsTheResourceAndThePathOrganisation() {
    NotFoundException refusal =
        catchThrowableOfType(
            NotFoundException.class,
            () ->
                OrganisationScope.authorise(
                    "address", "addressId", "abc", "org-1", "org-2", DETAIL));

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            OrganisationScopeTest.class, () -> refusal.logRefusal(LOG.atWarn()));

    assertThat(refusal.detail()).isEqualTo(DETAIL);
    assertThat(refusal.getMessage()).contains("org-1").contains("org-2");
    CapturedLogs.assertOneLineWithFields(
        events,
        Level.WARN,
        "Resource not found",
        Map.of(
            LogFields.EVENT_REASON, "organisation-mismatch",
            LogFields.TENANT_MESSAGE,
                "resourceType address, addressId abc, pathOrganisationId org-1"));
  }
}
