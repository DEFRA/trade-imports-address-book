package uk.gov.defra.trade.imports.addressbook.exceptions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(GlobalExceptionHandlerWebMvcTest.FailingController.class)
@Import({GlobalExceptionHandlerWebMvcTest.FailingController.class, GlobalExceptionHandler.class})
class GlobalExceptionHandlerWebMvcTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void unexpectedFailure_shouldAnswerTheInternalErrorProblemCarryingTheTraceId()
      throws Exception {
    mockMvc
        .perform(get("/failing").header("x-cdp-request-id", "trace-500"))
        .andExpect(status().isInternalServerError())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/internal-error",
                      "title": "Internal Server Error",
                      "status": 500,
                      "detail": "An unexpected error occurred. Please try again later.",
                      "traceId": "trace-500"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  void concurrentUpdate_shouldAnswerTheConflictProblemCarryingTheTraceId() throws Exception {
    mockMvc
        .perform(get("/conflicting").header("x-cdp-request-id", "trace-409"))
        .andExpect(status().isConflict())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "type": "https://api.cdp.defra.cloud/problems/conflict",
                      "title": "Conflict",
                      "status": 409,
                      "detail": "The resource was modified by another request",
                      "traceId": "trace-409"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @RestController
  static class FailingController {

    @GetMapping("/failing")
    String fail() {
      throw new IllegalStateException("failing on purpose");
    }

    @GetMapping("/conflicting")
    String conflict() {
      throw new OptimisticLockingFailureException("conflicting on purpose");
    }
  }
}
