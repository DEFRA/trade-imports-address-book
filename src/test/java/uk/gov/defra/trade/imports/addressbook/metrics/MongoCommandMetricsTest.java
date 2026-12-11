package uk.gov.defra.trade.imports.addressbook.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.assertOneLineWithFields;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs.loggedBy;
import static uk.gov.defra.trade.imports.addressbook.testsupport.ExternalCallMeters.durationCount;
import static uk.gov.defra.trade.imports.addressbook.testsupport.ExternalCallMeters.durationMillis;
import static uk.gov.defra.trade.imports.addressbook.testsupport.ExternalCallMeters.failureTotal;
import static uk.gov.defra.trade.imports.addressbook.testsupport.ExternalCallMeters.timedFailureLineFields;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.mongodb.MongoSocketReadException;
import com.mongodb.ServerAddress;
import com.mongodb.connection.ClusterId;
import com.mongodb.connection.ConnectionDescription;
import com.mongodb.connection.ServerId;
import com.mongodb.event.CommandFailedEvent;
import com.mongodb.event.CommandSucceededEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.bson.BsonDocument;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class MongoCommandMetricsTest {

  private static final ConnectionDescription CONNECTION =
      new ConnectionDescription(new ServerId(new ClusterId(), new ServerAddress()));

  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final MongoCommandMetrics listener =
      new MongoCommandMetrics(new ExternalCallRecorder(meterRegistry));

  @ParameterizedTest
  @ValueSource(strings = {"find", "findAndModify", "createIndexes"})
  void commandSucceeded_recordsAKnownCommandUnderItsOwnName(String commandName) {
    listener.commandSucceeded(succeeded(commandName, 5));

    assertThat(durationCount(meterRegistry, "mongodb", commandName)).isEqualTo(1);
    assertThat(failureTotal(meterRegistry, "mongodb", commandName)).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"hello", "killCursors"})
  void commandSucceeded_recordsAnUnknownCommandAsOther(String commandName) {
    listener.commandSucceeded(succeeded(commandName, 5));

    assertThat(durationCount(meterRegistry, "mongodb", "other")).isEqualTo(1);
    assertThat(failureTotal(meterRegistry, "mongodb", "other")).isZero();
  }

  @Test
  void commandSucceeded_recordsTheElapsedTime() {
    listener.commandSucceeded(succeeded("find", 12));

    assertThat(durationMillis(meterRegistry, "mongodb", "find")).isEqualTo(12);
  }

  @Test
  void commandFailed_recordsTheElapsedTimeAndAFailureAndLogsTheCausesClassAndMessage() {
    MongoSocketReadException cause = new MongoSocketReadException("closed", new ServerAddress());

    List<ILoggingEvent> lines =
        loggedBy(
            ExternalCallRecorder.class,
            () ->
                listener.commandFailed(
                    new CommandFailedEvent(
                        null,
                        1,
                        1,
                        CONNECTION,
                        "trade-imports-address-book",
                        "insert",
                        TimeUnit.MILLISECONDS.toNanos(3),
                        cause)));

    assertThat(durationMillis(meterRegistry, "mongodb", "insert")).isEqualTo(3);
    assertThat(failureTotal(meterRegistry, "mongodb", "insert")).isEqualTo(1);
    assertOneLineWithFields(
        lines,
        Level.WARN,
        "External call failed",
        timedFailureLineFields("mongodb/insert", Duration.ofMillis(3), cause));
  }

  @Test
  void commandSucceeded_recordsAReplyWithWriteErrorsAsAFailureNamedByTheirCodes() {
    BsonDocument reply =
        BsonDocument.parse(
            """
            {ok: 1, n: 0, writeErrors: [{index: 0, code: 11000,
              errmsg: "E11000 duplicate key error dup key: { postcode: \\"SW1A 1AA\\" }"}]}
            """);

    List<ILoggingEvent> lines =
        loggedBy(
            ExternalCallRecorder.class,
            () -> listener.commandSucceeded(succeeded("insert", 4, reply)));

    assertThat(durationCount(meterRegistry, "mongodb", "insert")).isEqualTo(1);
    assertThat(failureTotal(meterRegistry, "mongodb", "insert")).isEqualTo(1);
    assertOneLineWithFields(
        lines,
        Level.WARN,
        "External call failed",
        Map.of(
            "event.category", "external-call",
            "event.action", "mongodb/insert",
            "event.outcome", "failure",
            "event.duration", Duration.ofMillis(4).toNanos(),
            "error.type", MongoReplyWriteException.class.getName(),
            "error.message", "writeErrors codes [11000]"));
  }

  @Test
  void commandSucceeded_recordsAReplyWithAWriteConcernErrorAsAFailureNamedByItsCode() {
    BsonDocument reply =
        BsonDocument.parse(
            """
            {ok: 1, n: 1, writeConcernError: {code: 64, codeName: "WriteConcernFailed",
              errmsg: "waiting for replication timed out"}}
            """);

    List<ILoggingEvent> lines =
        loggedBy(
            ExternalCallRecorder.class,
            () -> listener.commandSucceeded(succeeded("update", 4, reply)));

    assertThat(durationCount(meterRegistry, "mongodb", "update")).isEqualTo(1);
    assertThat(failureTotal(meterRegistry, "mongodb", "update")).isEqualTo(1);
    assertOneLineWithFields(
        lines,
        Level.WARN,
        "External call failed",
        Map.of(
            "event.category", "external-call",
            "event.action", "mongodb/update",
            "event.outcome", "failure",
            "event.duration", Duration.ofMillis(4).toNanos(),
            "error.type", MongoReplyWriteException.class.getName(),
            "error.message", "writeConcernError code 64 WriteConcernFailed"));
  }

  private static CommandSucceededEvent succeeded(String commandName, long elapsedMillis) {
    return succeeded(commandName, elapsedMillis, BsonDocument.parse("{ok: 1}"));
  }

  private static CommandSucceededEvent succeeded(
      String commandName, long elapsedMillis, BsonDocument reply) {
    return new CommandSucceededEvent(
        null,
        1,
        1,
        CONNECTION,
        "trade-imports-address-book",
        commandName,
        reply,
        TimeUnit.MILLISECONDS.toNanos(elapsedMillis));
  }
}
