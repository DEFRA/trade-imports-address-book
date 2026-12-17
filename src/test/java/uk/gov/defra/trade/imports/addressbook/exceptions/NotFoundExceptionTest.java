package uk.gov.defra.trade.imports.addressbook.exceptions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs;

class NotFoundExceptionTest {

  private static final Logger LOG = LoggerFactory.getLogger(NotFoundExceptionTest.class);

  @Test
  void logRefusal_logsTheReasonAndTheResourceAtWarn_whenTheOrganisationMismatches() {
    NotFoundException refusal =
        NotFoundException.organisationMismatch(
            "address", "addressId", "addr-1", "org-path", "org-header", "Address not found");

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            NotFoundExceptionTest.class, () -> refusal.logRefusal(LOG.atWarn()));

    CapturedLogs.assertOneLineWithFields(
        events,
        Level.WARN,
        "Resource not found",
        Map.of(
            "event.reason", "organisation-mismatch",
            "tenant.message",
                "resourceType address, addressId addr-1, pathOrganisationId org-path"));
  }

  @Test
  void logRefusal_logsTheTransporterIdUnderTheNameTransporterId_whenTheTransporterIsNotFound() {
    NotFoundException refusal = NotFoundException.transporterNotFound("tr-1", "org-header");

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            NotFoundExceptionTest.class, () -> refusal.logRefusal(LOG.atWarn()));

    CapturedLogs.assertOneLineWithFields(
        events,
        Level.WARN,
        "Resource not found",
        Map.of("tenant.message", "resourceType transporter, transporterId tr-1"));
  }
}
