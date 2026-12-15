package uk.gov.defra.trade.imports.addressbook.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedConsole.captureSystemOut;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import uk.gov.defra.trade.imports.addressbook.filter.RequestTracingFilter;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedConsole;
import uk.gov.defra.trade.imports.addressbook.testsupport.FailingHealthCheckConfig;

class EcsLoggingIT extends IntegrationBase {

  private static final String UNKNOWN_PATH = "/actuator/info";
  private static final String UNKNOWN_ADDRESS_ID = "no-such-address";

  @Test
  void requestLogging_shouldWriteTheTraceMethodAndPathNestedWithTheLoggerThreadAndService() throws Exception {
    CapturedConsole console =
        consoleWhileLoggerAtDebug(
            RequestTracingFilter.class.getName(),
            () ->
                mockMvc
                    .perform(get(UNKNOWN_PATH).header("x-cdp-request-id", "test-trace-123"))
                    .andExpect(status().isNotFound()));

    JsonNode logJson = console.firstJsonLineWithMessage("Request completed");

    assertThat(logJson.has("@timestamp")).isTrue();
    assertThat(logJson.path("log.level").asText()).isEqualTo("DEBUG");
    assertThat(logJson.path("message").asText()).isEqualTo("Request completed");
    assertThat(logJson.path("http").path("response").path("status_code").asInt()).isEqualTo(404);
    assertThat(logJson.path("trace").path("id").asText()).isEqualTo("test-trace-123");
    assertThat(logJson.path("http").path("request").path("method").asText()).isEqualTo("GET");
    assertThat(logJson.path("url").path("path").asText()).isEqualTo(UNKNOWN_PATH);
    assertThat(logJson.path("log").path("logger").asText()).isNotBlank();
    assertThat(logJson.path("process").path("thread").path("name").asText()).isNotBlank();
    assertThat(logJson.has("service.name")).isTrue();
    assertThat(logJson.has("service.version")).isTrue();
  }

  @Test
  void healthEndpoint_shouldBeFilteredFromLogs_whileOtherRequestsAreLogged() throws Exception {
    CapturedConsole console =
        consoleWhileLoggerAtDebug(
            RequestTracingFilter.class.getName(),
            () -> {
              mockMvc.perform(get("/health")).andExpect(status().isOk());
              mockMvc.perform(get(UNKNOWN_PATH)).andExpect(status().isNotFound());
            });

    assertThat(
            console.firstJsonLineWithMessage("Request completed").path("url").path("path").asText())
        .isEqualTo(UNKNOWN_PATH);
    assertThat(console.jsonLines())
        .noneMatch(line -> line.path("url").path("path").asText().contains("/health"));
  }

  @Test
  void missingTraceIdHeader_shouldOmitTraceId() throws Exception {
    CapturedConsole console =
        consoleWhileLoggerAtDebug(
            RequestTracingFilter.class.getName(),
            () -> mockMvc.perform(get(UNKNOWN_PATH)).andExpect(status().isNotFound()));

    assertThat(console.jsonLines())
        .filteredOn(EcsLoggingIT::isRequestLine)
        .isNotEmpty()
        .noneMatch(line -> line.has("trace") || line.has("trace.id"));
  }

  @Test
  void organisationRequest_shouldCarryTheOrganisationNestedAndTheAddressIdInTheTenantMessage()
      throws Exception {
    CapturedConsole console =
        consoleWhileLoggerAtDebug(
            RequestTracingFilter.class.getName(),
            () -> getAddressAs(ORGANISATION_ID, ORGANISATION_ID, UNKNOWN_ADDRESS_ID)
                .andExpect(status().isNotFound()));

    JsonNode logJson =
        console.firstJsonLineWithMessage("Resource not found");

    assertThat(logJson.path("log.level").asText()).isEqualTo("WARN");
    assertThat(logJson.path("tenant").path("id").asText()).isEqualTo(ORGANISATION_ID);
    assertThat(logJson.path("tenant").path("message").asText())
        .isEqualTo("resource address, resourceId " + UNKNOWN_ADDRESS_ID);
  }

  @Nested
  @Import(FailingHealthCheckConfig.class)
  class WithAFailingHealthCheck {

    @Autowired private MockMvc mockMvcWithFailingHealthCheck;

    @Test
    void healthEndpoint_shouldWriteOnlyTheHealthCheckWarning_whenAHealthCheckFails()
        throws Exception {
      CapturedConsole console =
          consoleWhileLoggerAtDebug(
              RequestTracingFilter.class.getName(),
              () -> {
                mockMvcWithFailingHealthCheck
                    .perform(get("/health"))
                    .andExpect(status().isServiceUnavailable());
                mockMvcWithFailingHealthCheck
                    .perform(get("/actuator/info"))
                    .andExpect(status().isNotFound());
              });

      assertThat(console.jsonLines())
          .extracting(line -> line.path("url").path("path").asText())
          .contains("/actuator/info");
      assertThat(console.jsonLines())
          .filteredOn(line -> line.path("url").path("path").asText().equals("/health"))
          .extracting(
              line -> line.path("log.level").asText(), line -> line.path("message").asText())
          .containsExactly(tuple("WARN", "Health check failed"));
    }
  }

  private static CapturedConsole consoleWhileLoggerAtDebug(String loggerName, Requests requests)
      throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(loggerName);
    Level configuredLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    CapturedConsole console = captureSystemOut();
    try (console) {
      requests.perform();
    } finally {
      logger.setLevel(configuredLevel);
    }
    return console;
  }

  private static boolean isRequestLine(JsonNode line) {
    return line.path("url").has("path");
  }

  @FunctionalInterface
  private interface Requests {
    void perform() throws Exception;
  }
}
