package uk.gov.defra.trade.imports.addressbook.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import static uk.gov.defra.trade.imports.addressbook.logging.LogFields.HTTP_REQUEST_METHOD;
import static uk.gov.defra.trade.imports.addressbook.logging.LogFields.HTTP_RESPONSE_STATUS_CODE;
import static uk.gov.defra.trade.imports.addressbook.logging.LogFields.TRACE_ID;
import static uk.gov.defra.trade.imports.addressbook.logging.LogFields.URL_PATH;

/**
 * Populates MDC with request tracing metadata for ECS structured logging.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class RequestTracingFilter extends OncePerRequestFilter {

  private final String header;

  RequestTracingFilter(@Value("${cdp.tracing.header-name}") String header) {
    this.header = header;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    try {
      String traceId = request.getHeader(header);
      if (traceId != null && !traceId.isBlank()) {
        MDC.put(TRACE_ID, traceId);
      }
      MDC.put(HTTP_REQUEST_METHOD, request.getMethod());
      MDC.put(URL_PATH, request.getRequestURI());

      chain.doFilter(request, response);

      log.atDebug()
          .addKeyValue(HTTP_RESPONSE_STATUS_CODE, response.getStatus())
          .log("Request completed");
    } finally {
      MDC.clear();
    }
  }
}
