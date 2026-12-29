package uk.gov.defra.trade.imports.addressbook.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class HttpProxyIT extends IntegrationBase {

  @DynamicPropertySource
  static void httpProxy(DynamicPropertyRegistry registry) {
    registry.add("HTTP_PROXY", () -> "http://proxy.example:3128");
  }

  @Test
  void startup_withHttpProxySet_leavesTheJvmWideProxySettingsUnset() {
    assertThat(List.of("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort"))
        .isNotEmpty()
        .allSatisfy(property -> assertThat(System.getProperty(property)).as(property).isNull());
    assertThat(ProxySelector.getDefault().select(URI.create("https://example.com")))
        .containsExactly(Proxy.NO_PROXY);
  }
}
