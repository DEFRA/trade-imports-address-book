package uk.gov.defra.trade.imports.addressbook.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.gov.defra.trade.imports.addressbook.logging.LogFields.TRACE_ID;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import uk.gov.defra.trade.imports.addressbook.address.AddressService;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs;

class GlobalExceptionHandlerTest {

  private GlobalExceptionHandler exceptionHandler;

  @BeforeEach
  void setUp() {
    exceptionHandler = new GlobalExceptionHandler();
    MDC.clear();
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
  }

  @Test
  void handleValidationException_shouldReturn400WithAnErrorsMapKeyedByFieldAndTraceId() {
    MDC.put(TRACE_ID, "trace-abc");

    ResponseEntity<ValidationProblem> response =
        exceptionHandler.handleValidationException(
            validationException(
                new FieldError("addressRequest", "addressLine1", "Enter address line 1"),
                new FieldError("addressRequest", "email", "Enter an email address")));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

    ValidationProblem body = response.getBody();
    assertThat(body).isNotNull();
    assertThat(body.type())
        .isEqualTo("https://api.cdp.defra.cloud/problems/validation-error");
    assertThat(body.title()).isEqualTo("Validation Error");
    assertThat(body.status()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    assertThat(body.traceId()).isEqualTo("trace-abc");

    Map<String, List<String>> errors = body.errors();
    assertThat(errors).containsKey("addressLine1");
    assertThat(errors.get("addressLine1")).containsExactly("Enter address line 1");
    assertThat(errors.get("email")).containsExactly("Enter an email address");
  }

  @Test
  void handleValidationException_shouldCollapseMultipleMessagesForOneFieldIntoAList() {
    ResponseEntity<ValidationProblem> response =
        exceptionHandler.handleValidationException(
            validationException(
                new FieldError("addressRequest", "name", "must not be blank"),
                new FieldError("addressRequest", "name", "size must be at most 255")));

    assertThat(response.getBody().errors().get("name"))
        .containsExactly("must not be blank", "size must be at most 255");
  }

  @Test
  void handleBadRequestException_shouldReturnDistinct400ShapeWithNoErrorsMap() {
    MDC.put(TRACE_ID, "trace-xyz");

    ResponseEntity<Problem> response =
        exceptionHandler.handleBadRequestException(
            new BadRequestException("Trade-Imports-Crn header is required"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

    Problem body = response.getBody();
    assertThat(body).isNotNull();
    assertThat(body.type())
        .isEqualTo("https://api.cdp.defra.cloud/problems/bad-request");
    assertThat(body.title()).isEqualTo("Bad Request");
    assertThat(body.detail()).isEqualTo("Trade-Imports-Crn header is required");
    assertThat(body.traceId()).isEqualTo("trace-xyz");
  }

  @Test
  void handleValidationException_andBadRequestException_shouldProduceDistinct400Shapes() {
    MDC.put(TRACE_ID, "trace-shared");

    ValidationProblem validation =
        exceptionHandler
            .handleValidationException(
                validationException(
                    new FieldError("addressRequest", "postcode", "Enter a postcode")))
            .getBody();
    Problem badRequest =
        exceptionHandler
            .handleBadRequestException(new BadRequestException("missing header"))
            .getBody();

    assertThat(validation.status()).isEqualTo(badRequest.status());
    assertThat(validation.errors()).isNotEmpty();
    assertThat(badRequest.type()).isNotEqualTo(validation.type());
  }

  @Test
  void handleNotFoundException_shouldReturn404ProblemJsonWithTraceId() {
    MDC.put(TRACE_ID, "trace-404");

    ResponseEntity<Problem> response =
        exceptionHandler.handleNotFoundException(unknownAddressRefusal());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    Problem body = response.getBody();
    assertThat(body.type())
        .isEqualTo("https://api.cdp.defra.cloud/problems/not-found");
    assertThat(body.title()).isEqualTo("Resource Not Found");
    assertThat(body.detail()).isEqualTo("Address not found");
    assertThat(body.traceId()).isEqualTo("trace-404");
  }

  @Test
  void handleException_shouldReturn500InternalErrorProblem() {
    ResponseEntity<Problem> response =
        exceptionHandler.handleException(new RuntimeException("boom"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    Problem body = response.getBody();
    assertThat(body.type())
        .isEqualTo("https://api.cdp.defra.cloud/problems/internal-error");
    assertThat(body.title()).isEqualTo("Internal Server Error");
    assertThat(body.detail())
        .isEqualTo("An unexpected error occurred. Please try again later.");
  }

  @Test
  void handleTypeMismatch_shouldReturn400BadRequestProblemNamingTheParameter() {
    MethodParameter parameter = validationTargetParameter();
    MethodArgumentTypeMismatchException ex =
        new MethodArgumentTypeMismatchException("abc", Integer.class, "page", parameter, null);

    ResponseEntity<Problem> response = exceptionHandler.handleTypeMismatch(ex);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    Problem body = response.getBody();
    assertThat(body).isNotNull();
    assertThat(body.detail()).contains("page");
    assertThat(body.traceId()).isNull();
  }

  @Test
  void handleMessageNotReadable_shouldReturn400BadRequestProblem() {
    MDC.put(TRACE_ID, "trace-malformed");

    ResponseEntity<Problem> response =
        exceptionHandler.handleMessageNotReadable(
            new HttpMessageNotReadableException(
                "JSON parse error", null, new MockHttpInputMessage(new byte[0])));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    Problem body = response.getBody();
    assertThat(body.type())
        .isEqualTo("https://api.cdp.defra.cloud/problems/bad-request");
    assertThat(body.traceId()).isEqualTo("trace-malformed");
  }

  @Test
  void handleMessageNotReadable_logsTheStandInWithoutTheQuotedInput() {
    HttpMessageNotReadableException ex =
        new HttpMessageNotReadableException(
            "JSON parse error: Unexpected character at '1 High Street'",
            null,
            new MockHttpInputMessage(new byte[0]));

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class, () -> exceptionHandler.handleMessageNotReadable(ex));

    ILoggingEvent line =
        CapturedLogs.assertOneLine(events, Level.WARN, "Malformed request body");
    assertThat(CapturedLogs.keyValues(line)).isEmpty();
    CapturedLogs.assertLogsStandInFor(line, HttpMessageNotReadableException.class);
  }

  @Test
  void handleTypeMismatch_shouldLogTheStandInAndNoValue() {
    MethodArgumentTypeMismatchException ex =
        new MethodArgumentTypeMismatchException(
            "rejected-page-value", Integer.class, "page", validationTargetParameter(), null);

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class, () -> exceptionHandler.handleTypeMismatch(ex));

    ILoggingEvent line = CapturedLogs.assertOneLine(events, Level.WARN, "Malformed parameter");
    assertThat(CapturedLogs.keyValues(line))
        .isEqualTo(Map.of("tenant.message", NamedValuesText.of("parameter", "page")));
    CapturedLogs.assertLogsStandInFor(line, MethodArgumentTypeMismatchException.class);
    assertThat(CapturedLogs.asWrittenByEcsEncoder(line).toString())
        .doesNotContain("rejected-page-value");
  }

  @Test
  void handleOptimisticLocking_shouldReturn409ConflictProblem() {
    ResponseEntity<Problem> response =
        exceptionHandler.handleOptimisticLocking(new OptimisticLockingFailureException("stale"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    Problem body = response.getBody();
    assertThat(body.type())
        .isEqualTo("https://api.cdp.defra.cloud/problems/conflict");
    assertThat(body.title()).isEqualTo("Conflict");
    assertThat(body.detail()).isEqualTo("The resource was modified by another request");
  }

  @Test
  void handleNotFoundException_shouldOmitTraceIdWhenAbsentFromMdc() {
    ResponseEntity<Problem> response =
        exceptionHandler.handleNotFoundException(unknownAddressRefusal());

    assertThat(response.getBody().traceId()).isNull();
  }

  @Test
  void handleNotFoundException_logsAnUnknownAddressWithTheAddressIdAndOrganisationId() {
    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class,
            () -> exceptionHandler.handleNotFoundException(unknownAddressRefusal()));

    CapturedLogs.assertOneLineWithFieldsAndCause(
        events,
        Level.WARN,
        "Resource not found",
        Map.of(
            "event.reason", "address-not-found",
            "tenant.message", "resourceType address, addressId addr-1"),
        NotFoundException.class,
        "Address addr-1 not found in organisation org-a");
  }

  @Test
  void handleNotFoundException_logsAnOrganisationMismatchWithBothOrganisationIds() {
    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class,
            () ->
                exceptionHandler.handleNotFoundException(
                    NotFoundException.organisationMismatch(
                        AddressService.ADDRESS, "addr-1", "org-path", "org-header")));

    CapturedLogs.assertOneLineWithFieldsAndCause(
        events,
        Level.WARN,
        "Resource not found",
        Map.of(
            "event.reason", "organisation-mismatch",
            "tenant.message",
                "resourceType address, addressId addr-1, pathOrganisationId org-path"),
        NotFoundException.class,
        "Organisation mismatch: path orgId org-path is not the caller's organisation"
            + " org-header");
  }

  @Test
  void handleNotFoundException_answersAnOrganisationMismatchWithTheUnknownAddressBody() {
    MDC.put(TRACE_ID, "trace-404");

    Problem mismatch =
        exceptionHandler
            .handleNotFoundException(
                NotFoundException.organisationMismatch(
                    AddressService.ADDRESS, "addr-1", "org-path", "org-header"))
            .getBody();
    Problem unknownAddress =
        exceptionHandler.handleNotFoundException(unknownAddressRefusal()).getBody();

    assertThat(mismatch).isEqualTo(unknownAddress);
    assertThat(mismatch.detail()).isEqualTo("Address not found");
  }

  @Test
  void handleValidationException_shouldLogTheRejectedFieldNamesButNotTheirValues() {
    BindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "addressRequest");
    bindingResult.addError(
        new FieldError(
            "addressRequest",
            "email",
            "jo.bloggs@example.com.invalid@",
            false,
            null,
            null,
            "Enter an email address in the correct format"));

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class,
            () ->
                exceptionHandler.handleValidationException(
                    new MethodArgumentNotValidException(validationTargetParameter(), bindingResult)));

    CapturedLogs.assertOneLineWithFields(
        events, Level.WARN, "Validation error", Map.of("tenant.message", "fields email"));
  }

  @Test
  void handleOptimisticLocking_shouldLogOneWarningWithAFixedMessageAndTheThrowable() {
    OptimisticLockingFailureException exception = new OptimisticLockingFailureException("stale");

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class,
            () -> exceptionHandler.handleOptimisticLocking(exception));

    CapturedLogs.assertOneLineWithFieldsAndCause(
        events,
        Level.WARN,
        "Optimistic locking failure",
        Map.of(),
        OptimisticLockingFailureException.class,
        "stale");
  }

  @Test
  void handleBadRequestException_shouldLogOneWarningWithAFixedMessageAndTheThrowable() {
    BadRequestException exception =
        new BadRequestException("Trade-Imports-Crn header is required");

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class,
            () -> exceptionHandler.handleBadRequestException(exception));

    CapturedLogs.assertOneLineWithFieldsAndCause(
        events,
        Level.WARN,
        "Bad request",
        Map.of(),
        BadRequestException.class,
        "Trade-Imports-Crn header is required");
  }

  @Test
  void handleException_shouldLogOneErrorWithAFixedMessageAndTheThrowable() {
    RuntimeException exception = new RuntimeException("boom");

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            GlobalExceptionHandler.class, () -> exceptionHandler.handleException(exception));

    CapturedLogs.assertOneLineWithFieldsAndCause(
        events, Level.ERROR, "Unexpected error", Map.of(), RuntimeException.class, "boom");
  }

  @SuppressWarnings("unused")
  private void validationTarget(Object body) {}

  private MethodParameter validationTargetParameter() {
    try {
      Method method = this.getClass().getDeclaredMethod("validationTarget", Object.class);
      return new MethodParameter(method, 0);
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException("Failed to find the validation target method", e);
    }
  }

  private MethodArgumentNotValidException validationException(FieldError... fieldErrors) {
    BindingResult bindingResult = mock(BindingResult.class);
    when(bindingResult.getFieldErrors()).thenReturn(List.of(fieldErrors));
    return new MethodArgumentNotValidException(validationTargetParameter(), bindingResult);
  }

  private static NotFoundException unknownAddressRefusal() {
    return NotFoundException.notFound(AddressService.ADDRESS, "addr-1", "org-a");
  }
}
