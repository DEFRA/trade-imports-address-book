package uk.gov.defra.trade.imports.addressbook.configuration;

import jakarta.annotation.PostConstruct;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import uk.gov.defra.trade.imports.addressbook.logging.ExceptionWithoutInput;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.slf4j.spi.LoggingEventBuilder;

/**
 * Routes outbound HTTP and HTTPS through {@code cdp.proxyUrl} ({@code HTTP_PROXY}), except loopback
 * and internal CDP hosts. Sets the JVM proxy system properties and installs a matching
 * {@link ProxySelector}.
 */
@Configuration
@Slf4j
public class ProxyConfig {

  private static final String PROXY = "proxy";
  static final String NON_PROXY_HOSTS = "localhost|127.*|[::1]|*.cdp-int.defra.cloud";

  private final String httpProxy;

  public ProxyConfig(@Value("${cdp.proxyUrl}") String httpProxy) {
    this.httpProxy = httpProxy;
  }

  @PostConstruct
  public void configureProxy() {
    if (httpProxy == null || httpProxy.isBlank()) {
      log.info("No HTTP_PROXY configured - using direct connections");
      return;
    }

    String proxyUrl = httpProxy.strip();
    try {
      URI proxyUri = URI.create(proxyUrl);
      String proxyHost = proxyUri.getHost();
      int proxyPort = proxyUri.getPort();

      if (proxyHost == null || proxyPort == -1) {
        LogFields.withTenantMessage(
                log.atWarn(), NamedValuesText.of(PROXY, redactCredentials(proxyUrl)))
            .log("Invalid HTTP_PROXY format, expected http://host:port");
        return;
      }

      System.setProperty("http.proxyHost", proxyHost);
      System.setProperty("http.proxyPort", String.valueOf(proxyPort));
      System.setProperty("https.proxyHost", proxyHost);
      System.setProperty("https.proxyPort", String.valueOf(proxyPort));
      System.setProperty("http.nonProxyHosts", NON_PROXY_HOSTS);
      System.setProperty("https.nonProxyHosts", NON_PROXY_HOSTS);

      configureProxyAuthentication(proxyHost, proxyPort, proxyUri.getUserInfo());

      ProxySelector.setDefault(createNonProxyAwareSelector(proxyHost, proxyPort));

      LogFields.withTenantMessage(
              log.atInfo(), NamedValuesText.of("host", proxyHost, "port", proxyPort))
          .log("HTTP proxy configured");

    } catch (IllegalArgumentException e) {
      LogFields.withTenantMessage(
              withParseReason(log.atError(), e),
              NamedValuesText.of(PROXY, redactCredentials(proxyUrl)))
          .setCause(ExceptionWithoutInput.standingInFor(e))
          .log("Failed to parse HTTP_PROXY");
    }
  }

  private static LoggingEventBuilder withParseReason(
      LoggingEventBuilder line, IllegalArgumentException e) {
    String reason = parseReasonOf(e);
    return reason == null ? line : line.addKeyValue(LogFields.EVENT_REASON, reason);
  }

  private static String parseReasonOf(IllegalArgumentException e) {
    return e.getCause() instanceof URISyntaxException syntax ? syntax.getReason() : null;
  }

  static String redactCredentials(String proxyUrl) {
    return proxyUrl.replaceFirst("(?s)^([^/@]*//)?.*@", "$1***@");
  }

  static boolean shouldBypassProxy(String host) {
    if (host == null) {
      return false;
    }
    if ("localhost".equals(host) || "127.0.0.1".equals(host) || "[::1]".equals(host)) {
      return true;
    }
    return host.endsWith(".cdp-int.defra.cloud");
  }

  private static void configureProxyAuthentication(
      String proxyHost, int proxyPort, String userInfo) {
    if (userInfo == null || userInfo.isBlank()) {
      return;
    }

    String[] parts = userInfo.split(":", 2);
    String username = parts[0];
    String password = parts.length > 1 ? parts[1] : "";
    System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
    Authenticator.setDefault(
        new Authenticator() {
          @Override
          protected PasswordAuthentication getPasswordAuthentication() {
            if (getRequestorType() != RequestorType.PROXY) {
              return null;
            }
            if (!proxyHost.equals(getRequestingHost()) || proxyPort != getRequestingPort()) {
              return null;
            }
            return new PasswordAuthentication(username, password.toCharArray());
          }
        });
    log.info("HTTP proxy authentication configured");
  }

  private static ProxySelector createNonProxyAwareSelector(String proxyHost, int proxyPort) {
    Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(proxyHost, proxyPort));
    return new ProxySelector() {
      @Override
      public List<Proxy> select(URI uri) {
        if (shouldBypassProxy(uri.getHost())) {
          return List.of(Proxy.NO_PROXY);
        }
        return List.of(proxy);
      }

      @Override
      public void connectFailed(URI uri, SocketAddress sa, java.io.IOException ioe) {
        log.atDebug()
            .addKeyValue(LogFields.URL_FULL, withoutQuery(uri))
            .addKeyValue(LogFields.SERVER_ADDRESS, hostAndPortOf(sa))
            .setCause(ioe)
            .log("Proxy connection failed");
      }
    };
  }

  private static String withoutQuery(URI uri) {
    String text = uri.toString();
    int queryStart = text.indexOf('?');
    return queryStart == -1 ? text : text.substring(0, queryStart);
  }

  private static String hostAndPortOf(SocketAddress address) {
    return address instanceof InetSocketAddress inet
        ? inet.getHostString() + ":" + inet.getPort()
        : String.valueOf(address);
  }
}
