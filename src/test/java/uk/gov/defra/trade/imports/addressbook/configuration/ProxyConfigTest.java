package uk.gov.defra.trade.imports.addressbook.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs;

class ProxyConfigTest {

  private ProxySelector originalSelector;

  @BeforeEach
  void saveOriginalProxySelector() {
    originalSelector = ProxySelector.getDefault();
  }

  @AfterEach
  void cleanup() {
    System.clearProperty("http.proxyHost");
    System.clearProperty("http.proxyPort");
    System.clearProperty("https.proxyHost");
    System.clearProperty("https.proxyPort");
    System.clearProperty("http.nonProxyHosts");
    System.clearProperty("https.nonProxyHosts");
    ProxySelector.setDefault(originalSelector);
  }

  @Test
  void configureProxy_blankProxyUrl_leavesSystemPropertiesUnset() {
    ProxyConfig config = new ProxyConfig("   ");
    config.configureProxy();

    assertThat(System.getProperty("http.proxyHost")).isNull();
  }

  @Test
  void configureProxy_validUrl_setsSystemPropertiesAndNonProxyHosts() {
    ProxyConfig config = new ProxyConfig("http://localhost:3128");
    config.configureProxy();

    assertThat(System.getProperty("http.proxyHost")).isEqualTo("localhost");
    assertThat(System.getProperty("http.proxyPort")).isEqualTo("3128");
    assertThat(System.getProperty("https.proxyHost")).isEqualTo("localhost");
    assertThat(System.getProperty("https.proxyPort")).isEqualTo("3128");
    assertThat(System.getProperty("http.nonProxyHosts"))
        .isEqualTo(ProxyConfig.NON_PROXY_HOSTS);
    assertThat(System.getProperty("https.nonProxyHosts"))
        .isEqualTo(ProxyConfig.NON_PROXY_HOSTS);
  }

  @Test
  void configureProxy_invalidUrl_doesNotSetSystemProperties() {
    ProxyConfig config = new ProxyConfig("not-a-valid-uri");
    config.configureProxy();

    assertThat(System.getProperty("http.proxyHost")).isNull();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://proxy-user:s3cret-password@proxy example:3128",
        "proxy-user:s3cret-password@proxy.example:3128",
        "http://proxy-user:s3cret@password@proxy.example:3128"
      })
  void configureProxy_unusableUrlWithCredentials_logsRedactedUrlWithNoPartOfTheUserInfoInTheLine(
      String proxyUrl) {
    ProxyConfig config = new ProxyConfig(proxyUrl);

    List<ILoggingEvent> events = CapturedLogs.loggedBy(ProxyConfig.class, config::configureProxy);

    assertThat(System.getProperty("http.proxyHost")).isNull();
    assertThat(events)
        .isNotEmpty()
        .allSatisfy(
            event -> {
              assertThat(String.valueOf(CapturedLogs.keyValues(event).get("tenant.message")))
                  .contains("***@")
                  .doesNotContain("proxy-user")
                  .doesNotContain("password");
              assertThat(event.getFormattedMessage())
                  .doesNotContain("proxy-user")
                  .doesNotContain("password");
              assertThat(CapturedLogs.asWrittenByEcsEncoder(event).toString())
                  .doesNotContain("proxy-user")
                  .doesNotContain("password")
                  .doesNotContain("s3cret");
            });
  }

  @Test
  void configureProxy_unparseableUrl_setsNoProxyAndLogsOneErrorLineWithTheRedactedUrlAndTheParseReasonAndTheStandInAsItsCause() {
    ProxyConfig config = new ProxyConfig("http://proxy-user:s3cret-password@proxy example:3128");

    List<ILoggingEvent> events = CapturedLogs.loggedBy(ProxyConfig.class, config::configureProxy);

    assertThat(System.getProperty("http.proxyHost")).isNull();
    ILoggingEvent line = CapturedLogs.assertOneLine(events, Level.ERROR, "Failed to parse HTTP_PROXY");
    assertThat(CapturedLogs.keyValues(line))
        .isEqualTo(
            Map.of(
                LogFields.EVENT_REASON, "Illegal character in authority",
                LogFields.TENANT_MESSAGE, "proxy http://***@proxy example:3128"));
    CapturedLogs.assertLogsStandInFor(line, IllegalArgumentException.class);
  }

  @Test
  void configureProxy_portOutOfRange_logsOneErrorLineWithTheUrlAndNoEventReason() {
    ProxyConfig config = new ProxyConfig("http://proxy.example:99999");

    List<ILoggingEvent> events = CapturedLogs.loggedBy(ProxyConfig.class, config::configureProxy);

    ILoggingEvent line = CapturedLogs.assertOneLine(events, Level.ERROR, "Failed to parse HTTP_PROXY");
    assertThat(CapturedLogs.keyValues(line))
        .isEqualTo(Map.of(LogFields.TENANT_MESSAGE, "proxy http://proxy.example:99999"));
    CapturedLogs.assertLogsStandInFor(line, IllegalArgumentException.class);
  }

  @Test
  void configureProxy_urlWithoutPort_logsWarningAndLeavesConnectionsDirect() {
    ProxyConfig config = new ProxyConfig("http://proxy.example");

    List<ILoggingEvent> events = CapturedLogs.loggedBy(ProxyConfig.class, config::configureProxy);

    assertThat(System.getProperty("http.proxyHost")).isNull();
    CapturedLogs.assertOneLineWithFields(
        events,
        Level.WARN,
        "Invalid HTTP_PROXY format, expected http://host:port",
        Map.of("tenant.message", "proxy http://proxy.example"));
  }

  @Test
  void configureProxy_validUrl_setsHttpProxyHostAndHttpsProxyPortAndLogsHostAndPort() {
    ProxyConfig config = new ProxyConfig("http://proxy.example:3128");

    List<ILoggingEvent> events = CapturedLogs.loggedBy(ProxyConfig.class, config::configureProxy);

    assertThat(System.getProperty("http.proxyHost")).isEqualTo("proxy.example");
    assertThat(System.getProperty("https.proxyPort")).isEqualTo("3128");
    CapturedLogs.assertOneLineWithFields(
        events,
        Level.INFO,
        "HTTP proxy configured",
        Map.of("tenant.message", "host proxy.example, port 3128"));
  }

  @Test
  void
      proxySelector_connectFailed_logsOneDebugLineWithTheUrlWithoutItsQueryTheProxyHostAndPortAndTheCause() {
    ProxyConfig config = new ProxyConfig("http://proxy.example:3128");
    config.configureProxy();
    ProxySelector selector = ProxySelector.getDefault();

    List<ILoggingEvent> events =
        CapturedLogs.loggedBy(
            ProxyConfig.class,
            Level.DEBUG,
            () ->
                selector.connectFailed(
                    URI.create("http://external.example/api?token=abc"),
                    InetSocketAddress.createUnresolved("proxy.example", 3128),
                    new IOException("connection refused")));

    CapturedLogs.assertOneLineWithFieldsAndCause(
        events,
        Level.DEBUG,
        "Proxy connection failed",
        Map.of(
            LogFields.URL_FULL, "http://external.example/api",
            LogFields.SERVER_ADDRESS, "proxy.example:3128"),
        IOException.class,
        "connection refused");
  }

  @Test
  void redactCredentials_replacesUserInfoAndKeepsSchemeHostAndPort() {
    assertThat(ProxyConfig.redactCredentials("http://user:secret@proxy.example:3128"))
        .isEqualTo("http://***@proxy.example:3128");
  }

  @Test
  void redactCredentials_leavesUrlWithoutCredentialsUnchanged() {
    assertThat(ProxyConfig.redactCredentials("http://proxy.example:3128"))
        .isEqualTo("http://proxy.example:3128");
  }

  @Test
  void shouldBypassProxy_matchesLoopbackAndInternalCdpHosts() {
    assertThat(ProxyConfig.shouldBypassProxy("localhost")).isTrue();
    assertThat(ProxyConfig.shouldBypassProxy("127.0.0.1")).isTrue();
    assertThat(ProxyConfig.shouldBypassProxy("[::1]")).isTrue();
    assertThat(ProxyConfig.shouldBypassProxy("mongo.cdp-int.defra.cloud")).isTrue();
    assertThat(ProxyConfig.shouldBypassProxy("external.example.com")).isFalse();
  }

  @Test
  void proxySelector_bypassesLocalhost() throws Exception {
    ProxyConfig config = new ProxyConfig("http://proxy.example:3128");
    config.configureProxy();

    ProxySelector selector = ProxySelector.getDefault();
    assertThat(selector.select(URI.create("http://localhost:4566")))
        .containsExactly(Proxy.NO_PROXY);
    assertThat(selector.select(URI.create("http://external.example/api")))
        .extracting(Proxy::type)
        .containsExactly(Proxy.Type.HTTP);
  }

}
