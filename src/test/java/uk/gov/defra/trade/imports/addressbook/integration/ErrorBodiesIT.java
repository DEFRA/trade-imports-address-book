package uk.gov.defra.trade.imports.addressbook.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.json.JsonCompareMode;
import uk.gov.defra.trade.imports.addressbook.testsupport.JsonBodies;

class ErrorBodiesIT extends IntegrationBase {

  private static final String TRACE_HEADER = "x-cdp-request-id";
  private static final String ADDRESSES_PATH = "/organisation/{orgId}/addresses";

  @Autowired private TestRestTemplate restTemplate;

  @Test
  void listWithoutTheOrganisationHeader_shouldAnswerTheBadRequestProblemCarryingTheTraceId()
      throws Exception {
    mockMvc
        .perform(get(ADDRESSES_PATH, ORGANISATION_ID).header(TRACE_HEADER, "trace-missing-header"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/bad-request",
                      "title": "Bad Request",
                      "status": 400,
                      "detail": "Missing required header Trade-Imports-Organisation-Id",
                      "traceId": "trace-missing-header"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void listWithAMalformedOrganisationHeader_shouldAnswerTheBadRequestProblem() throws Exception {
    mockMvc
        .perform(
            get(ADDRESSES_PATH, ORGANISATION_ID)
                .header(ORG_HEADER, "not a valid id")
                .header(TRACE_HEADER, "trace-malformed-header"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/bad-request",
                      "title": "Bad Request",
                      "status": 400,
                      "detail": "Invalid Trade-Imports-Organisation-Id",
                      "traceId": "trace-malformed-header"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void listForAnotherOrganisation_shouldAnswerTheNotFoundProblem() throws Exception {
    mockMvc
        .perform(
            get(ADDRESSES_PATH, OTHER_ORG)
                .header(ORG_HEADER, ORGANISATION_ID)
                .header(TRACE_HEADER, "trace-other-org"))
        .andExpect(status().isNotFound())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/not-found",
                      "title": "Resource Not Found",
                      "status": 404,
                      "detail": "Resource not found",
                      "traceId": "trace-other-org"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void listWithANonNumericPage_shouldAnswerTheBadRequestProblemNamingTheParameter()
      throws Exception {
    mockMvc
        .perform(
            get(ADDRESSES_PATH, ORGANISATION_ID)
                .param("page", "abc")
                .header(ORG_HEADER, ORGANISATION_ID)
                .header(TRACE_HEADER, "trace-page"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/bad-request",
                      "title": "Bad Request",
                      "status": 400,
                      "detail": "Invalid value for parameter 'page'",
                      "traceId": "trace-page"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void postWithABlankName_shouldAnswerTheValidationProblemNamingTheField() throws Exception {
    mockMvc
        .perform(
            postAddressRequest(addressBody().blank("name").json())
                .header(TRACE_HEADER, "trace-validation"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/validation-error",
                      "title": "Validation Error",
                      "status": 400,
                      "detail": "Validation failed for one or more fields",
                      "traceId": "trace-validation",
                      "errors": {"name": ["Enter a name or organisation"]}
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void postWithMalformedJson_shouldAnswerTheBadRequestProblem() throws Exception {
    mockMvc
        .perform(postAddressRequest("{").header(TRACE_HEADER, "trace-malformed-body"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/bad-request",
                      "title": "Bad Request",
                      "status": 400,
                      "detail": "Malformed JSON request body",
                      "traceId": "trace-malformed-body"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void getAnUnknownAddress_shouldAnswerTheNotFoundProblem() throws Exception {
    mockMvc
        .perform(getAddressRequest(UNKNOWN_ID).header(TRACE_HEADER, "trace-unknown-address"))
        .andExpect(status().isNotFound())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/not-found",
                      "title": "Resource Not Found",
                      "status": 404,
                      "detail": "Address not found",
                      "traceId": "trace-unknown-address"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void unknownPath_shouldAnswerTheNotFoundErrorBody() {
    ResponseEntity<String> response = restTemplate.getForEntity("/no-such-path", String.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    JsonBodies.strictExceptFieldMatching("timestamp", "\\d{4}-\\d{2}-\\d{2}T.+")
        .assertIsMatch(
            """
            {
              "timestamp": "2026-01-01T00:00:00.000+00:00",
              "status": 404,
              "error": "Not Found",
              "path": "/no-such-path"
            }
            """,
            response.getBody());
  }
}
