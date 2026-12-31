package uk.gov.defra.trade.imports.addressbook.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.defra.trade.imports.addressbook.testsupport.CapturedConsole.captureSystemOutWhileLoggerAt;

import ch.qos.logback.classic.Level;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import uk.gov.defra.trade.imports.addressbook.filter.RequestTracingFilter;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedConsole;
import uk.gov.defra.trade.imports.addressbook.testsupport.FailingHealthCheckConfig;

class EcsLoggingIT extends IntegrationBase {

  private static final String UNKNOWN_PATH = "/actuator/info";
  private static final String UNKNOWN_ADDRESS_ID = "no-such-address";

  @Test
  void requestLogging_shouldWriteTheTraceMethodAndPathNestedWithTheLoggerThreadAndService() throws Exception {
    CapturedConsole console =
        captureSystemOutWhileLoggerAt(
            RequestTracingFilter.class.getName(),
            Level.DEBUG,
            () ->
                mockMvc
                    .perform(get(UNKNOWN_PATH).header("x-cdp-request-id", "test-trace-123"))
                    .andExpect(status().isNotFound()));

    JsonNode logJson = console.firstJsonLineWithMessage("Response sent");

    assertThat(logJson.has("@timestamp")).isTrue();
    assertThat(logJson.path("log.level").asString()).isEqualTo("DEBUG");
    assertThat(logJson.path("message").asString()).isEqualTo("Response sent");
    assertThat(logJson.path("http").path("response").path("status_code").asInt()).isEqualTo(404);
    assertThat(logJson.path("trace").path("id").asString()).isEqualTo("test-trace-123");
    assertThat(logJson.path("http").path("request").path("method").asString()).isEqualTo("GET");
    assertThat(logJson.path("url").path("path").asString()).isEqualTo(UNKNOWN_PATH);
    assertThat(logJson.path("log").path("logger").asString()).isNotBlank();
    assertThat(logJson.path("process").path("thread").path("name").asString()).isNotBlank();
    assertThat(logJson.has("service.name")).isTrue();
    assertThat(logJson.has("service.version")).isTrue();
  }

  @Test
  void healthEndpoint_shouldBeFilteredFromLogs_whileOtherRequestsAreLogged() throws Exception {
    CapturedConsole console =
        captureSystemOutWhileLoggerAt(
            RequestTracingFilter.class.getName(),
            Level.DEBUG,
            () -> {
              mockMvc.perform(get("/health")).andExpect(status().isOk());
              mockMvc.perform(get(UNKNOWN_PATH)).andExpect(status().isNotFound());
            });

    assertThat(
            console.firstJsonLineWithMessage("Response sent").path("url").path("path").asString())
        .isEqualTo(UNKNOWN_PATH);
    assertThat(console.jsonLines())
        .noneMatch(line -> line.path("url").path("path").asString().contains("/health"));
  }

  @Test
  void missingTraceIdHeader_shouldOmitTraceId() throws Exception {
    CapturedConsole console =
        captureSystemOutWhileLoggerAt(
            RequestTracingFilter.class.getName(),
            Level.DEBUG,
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
        captureSystemOutWhileLoggerAt(
            RequestTracingFilter.class.getName(),
            Level.DEBUG,
            () -> getAddressAs(ORGANISATION_ID, ORGANISATION_ID, UNKNOWN_ADDRESS_ID)
                .andExpect(status().isNotFound()));

    JsonNode logJson =
        console.firstJsonLineWithMessage("Resource not found");

    assertThat(logJson.path("log.level").asString()).isEqualTo("WARN");
    assertThat(logJson.path("tenant").path("id").asString()).isEqualTo(ORGANISATION_ID);
    assertThat(logJson.path("event").path("reason").asString()).isEqualTo("address-not-found");
    assertThat(logJson.path("tenant").path("message").asString())
        .isEqualTo("resourceType address, addressId " + UNKNOWN_ADDRESS_ID);
  }

  @Nested
  @Import(FailingHealthCheckConfig.class)
  class WithAFailingHealthCheck {

    @Autowired private MockMvc mockMvcWithFailingHealthCheck;

    @Test
    void healthEndpoint_shouldWriteOnlyTheHealthCheckWarning_whenAHealthCheckFails()
        throws Exception {
      CapturedConsole console =
          captureSystemOutWhileLoggerAt(
              RequestTracingFilter.class.getName(),
              Level.DEBUG,
              () -> {
                mockMvcWithFailingHealthCheck
                    .perform(get("/health"))
                    .andExpect(status().isServiceUnavailable());
                mockMvcWithFailingHealthCheck
                    .perform(get(UNKNOWN_PATH))
                    .andExpect(status().isNotFound());
              });

      assertThat(console.jsonLines())
          .extracting(line -> line.path("url").path("path").asString())
          .contains(UNKNOWN_PATH);
      assertThat(console.jsonLines())
          .filteredOn(line -> line.path("url").path("path").asString().equals("/health"))
          .extracting(
              line -> line.path("log.level").asString(), line -> line.path("message").asString())
          .containsExactly(tuple("WARN", "Health check failed"));
    }
  }

  private static boolean isRequestLine(JsonNode line) {
    return line.path("url").has("path");
  }
}
