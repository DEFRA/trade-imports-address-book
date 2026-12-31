package uk.gov.defra.trade.imports.addressbook.configuration;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.cfg.DateTimeFeature;

/**
 * Makes the whole API camelCase: the Spring-managed {@code JsonMapper} serialises and
 * deserialises with {@link PropertyNamingStrategies#LOWER_CAMEL_CASE}. Enum values stay
 * UPPER_SNAKE (their {@code name()}).
 *
 * <p>Unknown properties are ignored, not rejected, so a request body carrying server-assigned
 * fields such as {@code id}, {@code status} or timestamps is accepted and those fields dropped.
 */
@Configuration
public class JacksonConfig {

  @Bean
  public JsonMapperBuilderCustomizer apiJsonConventions() {
    return builder ->
        builder
            .propertyNamingStrategy(PropertyNamingStrategies.LOWER_CAMEL_CASE)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS);
  }
}
