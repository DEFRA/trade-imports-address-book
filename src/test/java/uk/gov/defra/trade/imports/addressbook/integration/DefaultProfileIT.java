package uk.gov.defra.trade.imports.addressbook.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import uk.gov.defra.trade.imports.addressbook.testsupport.ContainerImages;
import uk.gov.defra.trade.imports.addressbook.testsupport.LocalhostTlsCertificate;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "logging.config=classpath:logback-integration-test.xml")
@AutoConfigureTestRestTemplate
class DefaultProfileIT {

  private static final int MONGO_PORT = 27017;
  private static final String CERTIFICATE_KEY_FILE = "/etc/mongo/tls/localhost.pem";
  private static final String CA_FILE = "/etc/mongo/tls/ca.pem";
  private static final LocalhostTlsCertificate CERTIFICATE = LocalhostTlsCertificate.create();

  @SuppressWarnings("resource")
  private static final GenericContainer<?> MONGO_REQUIRING_TLS =
      new GenericContainer<>(ContainerImages.named("mongo"))
          .withExposedPorts(MONGO_PORT)
          .withCopyToContainer(
              Transferable.of(CERTIFICATE.certificateAndKeyPem()), CERTIFICATE_KEY_FILE)
          .withCopyToContainer(Transferable.of(CERTIFICATE.certificatePem()), CA_FILE)
          .withCommand(
              "--tlsMode", "requireTLS",
              "--tlsCertificateKeyFile", CERTIFICATE_KEY_FILE,
              "--tlsCAFile", CA_FILE,
              "--tlsAllowConnectionsWithoutCertificates")
          .waitingFor(Wait.forLogMessage(".*Waiting for connections.*", 1));

  static {
    MONGO_REQUIRING_TLS.start();
  }

  @DynamicPropertySource
  static void cdpVariables(DynamicPropertyRegistry registry) {
    registry.add(
        "MONGO_URI",
        () ->
            "mongodb://%s:%d/?tls=true"
                .formatted(
                    MONGO_REQUIRING_TLS.getHost(), MONGO_REQUIRING_TLS.getMappedPort(MONGO_PORT)));
    registry.add("TRUSTSTORE_CDP_ROOT_CA", CERTIFICATE::base64CertificatePem);
    registry.add("ENVIRONMENT", () -> "dev");
    registry.add("AWS_EMF_ENVIRONMENT", () -> "Local");
    registry.add("ADDRESS_TTL_DAYS", () -> "7");
    registry.add("ADDRESS_TTL_EXPIRY_ENABLED", () -> "true");
  }

  @Autowired private Environment environment;

  @Autowired private MongoTemplate mongoTemplate;

  @Autowired private ApplicationContext applicationContext;

  @Autowired private TestRestTemplate restTemplate;

  @Test
  void startsWithNoProfileActive() {
    assertThat(environment.getActiveProfiles()).isEmpty();
  }

  @Test
  void reachesMongoOverTlsTrustingTheCdpRootCertificate() {
    Document reply = mongoTemplate.executeCommand(new Document("ping", 1));

    assertThat(reply.get("ok", Number.class).intValue()).isEqualTo(1);
  }

  @Test
  void usesTheConfiguredDatabaseWhenOnlyTheMongoUriIsSet() {
    assertThat(mongoTemplate.getDb().getName()).isEqualTo("trade-imports-address-book");
  }

  @Test
  void registersNoMongoHealthCheck() {
    assertThat(applicationContext.containsBean("mongoHealthContributor")).isFalse();
    assertThat(applicationContext.containsBean("mongoHealthIndicator")).isFalse();
  }

  @Test
  void answersNotFoundForTheApiDocsAndSwaggerUi() {
    assertThat(restTemplate.getForEntity("/v3/api-docs", String.class).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(restTemplate.getForEntity("/swagger-ui/index.html", String.class).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }
}
