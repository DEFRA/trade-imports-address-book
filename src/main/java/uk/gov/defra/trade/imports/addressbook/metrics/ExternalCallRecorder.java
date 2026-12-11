package uk.gov.defra.trade.imports.addressbook.metrics;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.stereotype.Component;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;

/**
 * Records each call to a dependency as the timer {@code external.call.duration} and the
 * distribution summary {@code external.call.failure} (1 for a failure, 0 for a success), both
 * tagged {@code dependency} and {@code operation}, and logs it with the ECS {@code event.*} fields.
 * A failure's line also carries the throwable.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExternalCallRecorder {

  static final String DEPENDENCY_TAG = "dependency";

  private final MeterRegistry meterRegistry;

  /**
   * Records a call that succeeded.
   *
   * @param dependency the system called
   * @param operation what was asked of it, from a fixed set
   * @param elapsed how long the call took
   */
  public void recordSuccess(String dependency, String operation, Duration elapsed) {
    recordMeters(dependency, operation, elapsed, 0);
    logCall(
        Level.INFO,
        dependency + "/" + operation,
        "success",
        elapsed,
        null,
        "External call succeeded");
  }

  /**
   * Records a call that failed.
   *
   * @param dependency the system called
   * @param operation what was asked of it, from a fixed set
   * @param elapsed how long the call took
   * @param cause why it failed
   */
  public void recordFailure(
      String dependency, String operation, Duration elapsed, Throwable cause) {
    recordMeters(dependency, operation, elapsed, 1);
    logCall(
        Level.WARN,
        dependency + "/" + operation,
        "failure",
        elapsed,
        cause,
        "External call failed");
  }

  private void recordMeters(String dependency, String operation, Duration elapsed, int failure) {
    Tags tags = Tags.of(DEPENDENCY_TAG, dependency, "operation", operation);
    Timer.builder("external.call.duration").tags(tags).register(meterRegistry).record(elapsed);
    DistributionSummary.builder("external.call.failure")
        .tags(tags)
        .register(meterRegistry)
        .record(failure);
  }

  private static void logCall(
      Level level,
      String action,
      String outcome,
      Duration elapsed,
      Throwable cause,
      String message) {
    LoggingEventBuilder line =
        log.atLevel(level)
            .addKeyValue(LogFields.EVENT_CATEGORY, "external-call")
            .addKeyValue(LogFields.EVENT_ACTION, action)
            .addKeyValue(LogFields.EVENT_OUTCOME, outcome)
            .addKeyValue(LogFields.EVENT_DURATION, elapsed.toNanos());
    if (cause != null) {
      line.addKeyValue(LogFields.ERROR_TYPE, cause.getClass().getName());
      if (cause.getMessage() != null) {
        line.addKeyValue(LogFields.ERROR_MESSAGE, cause.getMessage());
      }
    }
    line.log(message);
  }
}
