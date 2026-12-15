package uk.gov.defra.trade.imports.addressbook.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.assertOneLine;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.assertOneLineWithFields;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.assertOneLineWithFieldsAndCause;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.keyValues;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.loggedBy;
import static uk.gov.defra.trade.imports.addressbook.testsupport.MongoClusterEvents.failing;
import static uk.gov.defra.trade.imports.addressbook.testsupport.MongoClusterEvents.primary;
import static uk.gov.defra.trade.imports.addressbook.testsupport.MongoClusterEvents.report;
import static uk.gov.defra.trade.imports.addressbook.testsupport.MongoClusterEvents.secondary;
import static uk.gov.defra.trade.imports.addressbook.testsupport.MongoClusterEvents.unchecked;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.mongodb.MongoSocketOpenException;
import com.mongodb.ServerAddress;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MongoAvailabilityTest {

  private static final ServerAddress FIRST = new ServerAddress("mongo-1", 27017);
  private static final ServerAddress SECOND = new ServerAddress("mongo-2", 27017);

  private final MongoAvailability availability = new MongoAvailability();

  @Test
  void state_isUnknownBeforeAnyServerIsChecked() {
    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNKNOWN);
  }

  @Test
  void state_isUnknownWhileAServerIsNotYetChecked() {
    report(availability, unchecked(FIRST));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNKNOWN);
  }

  @Test
  void state_isUnknownWhenTheDriverMonitorsNoServers() {
    report(availability);

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNKNOWN);
  }

  @Test
  void state_isAvailableWhileAConnectedServerAcceptsWrites() {
    report(availability, failing(FIRST), primary(SECOND));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.AVAILABLE);
  }

  @Test
  void state_isUnknownWhileOneServerHasFailedAndAnotherIsNotYetChecked() {
    report(availability, failing(FIRST), unchecked(SECOND));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNKNOWN);
  }

  @Test
  void state_isUnavailableOnceEveryServerHasFailedItsCheck() {
    report(availability, failing(FIRST), failing(SECOND));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNAVAILABLE);
  }

  @Test
  void state_isUnavailableWhenTheConnectedServersAreSecondariesAndTheRestHaveFailed() {
    report(availability, failing(FIRST), secondary(SECOND));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNAVAILABLE);
  }

  @Test
  void state_isUnknownWhileASecondaryIsConnectedAndAnotherServerIsNotYetChecked() {
    report(availability, secondary(FIRST), unchecked(SECOND));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNKNOWN);
  }

  @Test
  void state_isUnavailableOnceThePrimaryIsRemoved() {
    report(availability, failing(FIRST), primary(SECOND));

    report(availability, failing(FIRST));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNAVAILABLE);
  }

  @Test
  void state_isAvailableAgainOnceAServerRecovers() {
    report(availability, failing(FIRST));

    report(availability, primary(FIRST));

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.AVAILABLE);
  }

  @Test
  void clusterDescriptionChanged_logsOnceAtWarnNamingTheServersWithTheFailure_whenUnavailable() {
    report(availability, primary(FIRST), primary(SECOND));

    List<ILoggingEvent> lines =
        loggedBy(
            MongoAvailability.class,
            () -> {
              report(availability, failing(FIRST), failing(SECOND));
              report(availability, failing(FIRST), failing(SECOND));
            });

    assertOneLineWithFieldsAndCause(
        lines,
        Level.WARN,
        "MongoDB is unavailable, no server accepts writes",
        Map.of("tenant.message", "failedServers mongo-1:27017,mongo-2:27017"),
        MongoSocketOpenException.class,
        "refused");
  }

  @Test
  void clusterDescriptionChanged_logsOnceAtWarnNamingTheServersNoneWritable_whenThePrimaryIsLost() {
    report(availability, primary(FIRST), secondary(SECOND));

    List<ILoggingEvent> lines =
        loggedBy(
            MongoAvailability.class,
            () -> {
              report(availability, failing(FIRST), secondary(SECOND));
              report(availability, failing(FIRST), secondary(SECOND));
            });

    assertOneLineWithFieldsAndCause(
        lines,
        Level.WARN,
        "MongoDB is unavailable, no server accepts writes",
        Map.of("tenant.message", "connectedServers mongo-2:27017, failedServers mongo-1:27017"),
        MongoSocketOpenException.class,
        "refused");
  }

  @Test
  void clusterDescriptionChanged_logsOnceAtWarnNamingTheConnectedServersWithNoFailure_whenEveryServerIsASecondary() {
    report(availability, primary(FIRST), primary(SECOND));

    List<ILoggingEvent> lines =
        loggedBy(
            MongoAvailability.class,
            () -> {
              report(availability, secondary(FIRST), secondary(SECOND));
              report(availability, secondary(FIRST), secondary(SECOND));
            });

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNAVAILABLE);
    ILoggingEvent line =
        assertOneLine(lines, Level.WARN, "MongoDB is unavailable, no server accepts writes");
    assertThat(keyValues(line))
        .containsOnly(
            Map.entry("tenant.message", "connectedServers mongo-1:27017,mongo-2:27017"));
    assertThat(line.getThrowableProxy()).isNull();
  }

  @Test
  void clusterDescriptionChanged_logsOnceAtInfoNamingTheServers_whenTheDatabaseBecomesAvailable() {
    List<ILoggingEvent> lines =
        loggedBy(
            MongoAvailability.class,
            () -> {
              report(availability, primary(FIRST), unchecked(SECOND));
              report(availability, primary(FIRST), primary(SECOND));
            });

    assertOneLineWithFields(
        lines,
        Level.INFO,
        "MongoDB is available",
        Map.of("tenant.message", "servers mongo-1:27017,mongo-2:27017"));
  }

  @Test
  void clusterDescriptionChanged_turnsUnknownLoggingOnceAtWarnNamingTheServers_fromAvailable() {
    report(availability, primary(FIRST), primary(SECOND));

    List<ILoggingEvent> lines =
        loggedBy(
            MongoAvailability.class,
            () -> {
              report(availability, unchecked(FIRST), unchecked(SECOND));
              report(availability, unchecked(FIRST), unchecked(SECOND));
            });

    assertThat(availability.state()).isEqualTo(MongoAvailability.State.UNKNOWN);
    assertOneLineWithFields(
        lines,
        Level.WARN,
        "MongoDB availability is unknown until every server is checked",
        Map.of("tenant.message", "servers mongo-1:27017,mongo-2:27017"));
  }

  @Test
  void clusterDescriptionChanged_logsNothing_whileAnotherServerStillAcceptsWrites() {
    report(availability, primary(FIRST), primary(SECOND));

    List<ILoggingEvent> lines =
        loggedBy(
            MongoAvailability.class, () -> report(availability, failing(FIRST), primary(SECOND)));

    assertThat(lines).isEmpty();
  }
}
