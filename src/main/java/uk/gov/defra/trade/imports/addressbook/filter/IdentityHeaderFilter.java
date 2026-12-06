package uk.gov.defra.trade.imports.addressbook.filter;

import static uk.gov.defra.trade.imports.addressbook.filter.RequestTracingFilter.MDC_TRACE_ID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import uk.gov.defra.trade.imports.addressbook.exceptions.Problem;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;

/**
 * Enforces the trusted-forwarded-header identity contract on every {@code /organisation/**} request.
 *
 * <p>{@code Trade-Imports-Organisation-Id} is the sole tenant key for org-scoped reads and writes.
 * Missing, blank or malformed values fail fast with a 400 bad-request problem. When the path carries
 * an {@code orgId} segment it must equal the header value; mismatch returns 404 (no existence
 * disclosure). Rejections are written here as {@code application/problem+json}.
 *
 * <p>The header is trusted as the authenticated organisation id. README "Security and trust
 * boundary" states what must hold upstream for that to be safe.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@Slf4j
public class IdentityHeaderFilter extends OncePerRequestFilter {

  public static final String ORGANISATION_ID_HEADER = "Trade-Imports-Organisation-Id";

  private static final String BAD_REQUEST_TYPE =
      "https://api.cdp.defra.cloud/problems/bad-request";
  private static final String NOT_FOUND_TYPE = "https://api.cdp.defra.cloud/problems/not-found";
  private static final Pattern ORGANISATION_ID_VALUE =
      Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

  private final ObjectWriter problemWriter;

  public IdentityHeaderFilter(ObjectMapper objectMapper) {
    this.problemWriter =
        objectMapper.copy().setSerializationInclusion(JsonInclude.Include.NON_NULL).writer();
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !isOrganisationPath(organisationRequestPath(request));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {

    String organisationId = request.getHeader(ORGANISATION_ID_HEADER);
    if (isBlank(organisationId)) {
      String detail = "Missing required header " + ORGANISATION_ID_HEADER;
      refuseWithReason(
          response,
          HttpStatus.BAD_REQUEST,
          BAD_REQUEST_TYPE,
          "Bad Request",
          detail,
          "organisation-header-missing");
      return;
    }
    if (!ORGANISATION_ID_VALUE.matcher(organisationId).matches()) {
      String detail = "Invalid " + ORGANISATION_ID_HEADER;
      refuseWithReason(
          response,
          HttpStatus.BAD_REQUEST,
          BAD_REQUEST_TYPE,
          "Bad Request",
          detail,
          "organisation-header-malformed");
      return;
    }

    String pathOrgId = extractPathOrganisationId(organisationRequestPath(request));
    if (pathOrgId != null && !organisationId.equals(pathOrgId)) {
      refuseWithOrganisation(
          response,
          HttpStatus.NOT_FOUND,
          NOT_FOUND_TYPE,
          "Resource Not Found",
          "Resource not found",
          "organisation-mismatch",
          organisationId,
          "pathOrganisation",
          pathOrgId);
      return;
    }

    try {
      MDC.put(LogFields.TENANT_ID, organisationId);
      chain.doFilter(request, response);
    } finally {
      MDC.remove(LogFields.TENANT_ID);
    }
  }

  static String extractPathOrganisationId(String path) {
    if (path == null || !path.startsWith("/organisation/")) {
      return null;
    }
    int start = "/organisation/".length();
    int slash = path.indexOf('/', start);
    return slash < 0 ? path.substring(start) : path.substring(start, slash);
  }

  static String organisationRequestPath(HttpServletRequest request) {
    String servletPath = request.getServletPath();
    if (servletPath != null && !servletPath.isEmpty()) {
      return servletPath;
    }
    String uri = request.getRequestURI();
    if (uri == null) {
      return "";
    }
    String contextPath = request.getContextPath();
    if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
      return uri.substring(contextPath.length());
    }
    return uri;
  }

  private static boolean isOrganisationPath(String path) {
    return path != null && path.startsWith("/organisation/");
  }

  private void refuseWithReason(
      HttpServletResponse response,
      HttpStatus status,
      String type,
      String title,
      String detail,
      String reason)
      throws IOException {
    reject(
        response,
        status,
        type,
        title,
        detail,
        log.atWarn().addKeyValue(LogFields.EVENT_REASON, reason));
  }

  private void refuseWithOrganisation(
      HttpServletResponse response,
      HttpStatus status,
      String type,
      String title,
      String detail,
      String reason,
      String organisationId,
      Object... namedValues)
      throws IOException {
    reject(
        response,
        status,
        type,
        title,
        detail,
        log.atWarn()
            .addKeyValue(LogFields.EVENT_REASON, reason)
            .addKeyValue(LogFields.TENANT_ID, organisationId),
        namedValues);
  }

  private void reject(
      HttpServletResponse response,
      HttpStatus status,
      String type,
      String title,
      String detail,
      LoggingEventBuilder refusalLine,
      Object... namedValues)
      throws IOException {
    String traceId = MDC.get(MDC_TRACE_ID);
    LogFields.withTenantMessage(refusalLine, NamedValuesText.of(namedValues))
        .log("Refused request");

    Problem problem = new Problem(type, title, status.value(), detail, traceId);

    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.getOutputStream().write(problemWriter.writeValueAsBytes(problem));
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
