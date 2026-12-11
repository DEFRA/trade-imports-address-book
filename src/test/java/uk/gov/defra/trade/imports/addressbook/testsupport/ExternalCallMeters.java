package uk.gov.defra.trade.imports.addressbook.testsupport;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public final class ExternalCallMeters {

  private ExternalCallMeters() {}

  public static long durationCount(MeterRegistry registry, String dependency, String operation) {
    return duration(registry, dependency, operation).map(Timer::count).orElse(0L);
  }

  public static double durationMillis(
      MeterRegistry registry, String dependency, String operation) {
    return duration(registry, dependency, operation)
        .map(timer -> timer.totalTime(TimeUnit.MILLISECONDS))
        .orElse(0.0);
  }

  public static long failureCount(MeterRegistry registry, String dependency, String operation) {
    return failure(registry, dependency, operation).map(DistributionSummary::count).orElse(0L);
  }

  public static double failureTotal(MeterRegistry registry, String dependency, String operation) {
    return failure(registry, dependency, operation)
        .map(DistributionSummary::totalAmount)
        .orElse(0.0);
  }

  public static Map<String, Object> failureLineFields(String action, Throwable cause) {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("event.category", "external-call");
    fields.put("event.action", action);
    fields.put("event.outcome", "failure");
    fields.put("error.type", cause.getClass().getName());
    fields.put("error.message", cause.getMessage());
    return fields;
  }

  public static Map<String, Object> timedFailureLineFields(
      String action, Duration elapsed, Throwable cause) {
    Map<String, Object> fields = failureLineFields(action, cause);
    fields.put("event.duration", elapsed.toNanos());
    return fields;
  }

  private static Optional<Timer> duration(
      MeterRegistry registry, String dependency, String operation) {
    return Optional.ofNullable(
        registry
            .find("external.call.duration")
            .tags("dependency", dependency, "operation", operation)
            .timer());
  }

  private static Optional<DistributionSummary> failure(
      MeterRegistry registry, String dependency, String operation) {
    return Optional.ofNullable(
        registry
            .find("external.call.failure")
            .tags("dependency", dependency, "operation", operation)
            .summary());
  }
}
