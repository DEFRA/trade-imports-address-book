package uk.gov.defra.trade.imports.addressbook.exceptions;

import static uk.gov.defra.trade.imports.addressbook.logging.LogFields.TRACE_ID;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import uk.gov.defra.trade.imports.addressbook.logging.ExceptionWithoutInput;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;

/**
 * Global exception handler producing RFC 9457 {@code application/problem+json} responses, CDP
 * problem-family type URIs and a camelCase {@code traceId} extension.
 *
 * <p>A field-validation failure ({@link MethodArgumentNotValidException}) carries an {@code errors}
 * map keyed by the rejected field's Java name, such as {@code addressLine1}. Every other 400 carries
 * no {@code errors} key.
 *
 * <p>No problem body carries {@code instance}, so a cross-organisation 404 is identical to an
 * unknown-id 404.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

  private static final String PROBLEM_BASE = "https://api.cdp.defra.cloud/problems/";

  /** Field validation failure — 400 validation-error, WITH a per-field camelCase errors map. */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ValidationProblem> handleValidationException(
      MethodArgumentNotValidException ex) {
    String traceId = MDC.get(TRACE_ID);
    Map<String, List<String>> errors = new LinkedHashMap<>();
    for (FieldError error : ex.getBindingResult().getFieldErrors()) {
      errors
          .computeIfAbsent(error.getField(), key -> new ArrayList<>())
          .add(error.getDefaultMessage());
    }
    LogFields.withTenantMessage(log.atWarn(), NamedValuesText.of("fields", errors.keySet()))
        .log("Validation error");

    return problemResponse(
        HttpStatus.BAD_REQUEST,
        new ValidationProblem(
            PROBLEM_BASE + "validation-error",
            "Validation Error",
            HttpStatus.BAD_REQUEST.value(),
            "Validation failed for one or more fields",
            traceId,
            errors));
  }

  /**
   * A query or path parameter that could not be bound to its type, such as a non-numeric
   * {@code page} — 400 bad-request, NO errors map.
   */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<Problem> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
    String traceId = MDC.get(TRACE_ID);
    LogFields.withTenantMessage(log.atWarn(), NamedValuesText.of("parameter", ex.getName()))
        .setCause(ExceptionWithoutInput.standingInFor(ex))
        .log("Malformed parameter");

    return problemResponse(
        HttpStatus.BAD_REQUEST,
        problem(
            HttpStatus.BAD_REQUEST,
            "bad-request",
            "Bad Request",
            "Invalid value for parameter '" + ex.getName() + "'",
            traceId));
  }

  /** Malformed JSON request body — 400 bad-request, NO errors map. */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Problem> handleMessageNotReadable(HttpMessageNotReadableException ex) {
    String traceId = MDC.get(TRACE_ID);
    log.atWarn()
        .setCause(ExceptionWithoutInput.standingInFor(ex))
        .log("Malformed request body");

    return problemResponse(
        HttpStatus.BAD_REQUEST,
        problem(
            HttpStatus.BAD_REQUEST,
            "bad-request",
            "Bad Request",
            "Malformed JSON request body",
            traceId));
  }

  /** Concurrent update conflict — 409 conflict. */
  @ExceptionHandler(OptimisticLockingFailureException.class)
  public ResponseEntity<Problem> handleOptimisticLocking(OptimisticLockingFailureException ex) {
    String traceId = MDC.get(TRACE_ID);
    log.atWarn().setCause(ex).log("Optimistic locking failure");

    return problemResponse(
        HttpStatus.CONFLICT,
        problem(
            HttpStatus.CONFLICT,
            "conflict",
            "Conflict",
            "The resource was modified by another request",
            traceId));
  }

  /** Malformed request that never reached body validation — 400 bad-request, NO errors map. */
  @ExceptionHandler(BadRequestException.class)
  public ResponseEntity<Problem> handleBadRequestException(BadRequestException ex) {
    String traceId = MDC.get(TRACE_ID);
    log.atWarn().setCause(ex).log("Bad request");

    return problemResponse(
        HttpStatus.BAD_REQUEST,
        problem(HttpStatus.BAD_REQUEST, "bad-request", "Bad Request", ex.getMessage(), traceId));
  }

  /** Unknown / cross-org id, or a PUT on a tombstone — 404 not-found. */
  @ExceptionHandler(NotFoundException.class)
  public ResponseEntity<Problem> handleNotFoundException(NotFoundException ex) {
    String traceId = MDC.get(TRACE_ID);
    LogFields.withTenantMessage(
            LogFields.withReference(log.atWarn(), ex.resourceId()),
            NamedValuesText.of(
                "pathOrganisation", ex.pathOrganisation(), "resource", ex.resource()))
        .setCause(ex)
        .log("Resource not found");

    return problemResponse(
        HttpStatus.NOT_FOUND,
        problem(
            HttpStatus.NOT_FOUND, "not-found", "Resource Not Found", ex.detail(), traceId));
  }

  /** Unexpected error — 500 internal-error. */
  @ExceptionHandler(RuntimeException.class)
  public ResponseEntity<Problem> handleException(RuntimeException ex) {
    String traceId = MDC.get(TRACE_ID);
    log.atError().setCause(ex).log("Unexpected error");

    return problemResponse(
        HttpStatus.INTERNAL_SERVER_ERROR,
        problem(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "internal-error",
            "Internal Server Error",
            "An unexpected error occurred. Please try again later.",
            traceId));
  }

  private Problem problem(
      HttpStatus status, String typeSlug, String title, String detail, String traceId) {
    return new Problem(PROBLEM_BASE + typeSlug, title, status.value(), detail, traceId);
  }

  private <T> ResponseEntity<T> problemResponse(HttpStatus status, T body) {
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(body);
  }
}
