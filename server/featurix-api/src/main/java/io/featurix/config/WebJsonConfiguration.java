package io.featurix.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.http.codec.json.JacksonJsonDecoder;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/**
 * Central Jackson 3 and WebFlux JSON codec configuration for API payloads. Unknown JSON properties
 * are rejected, scalar coercion into text fields is disabled, and RFC 7807 problem details are
 * flattened consistently for both the running application and standalone contract tests.
 */
@Configuration(proxyBeanMethods = false)
public class WebJsonConfiguration {

    /**
     * Customizes the Spring Boot {@link JsonMapper} bean after Boot's own customizers so API
     * payloads fail on unknown properties.
     *
     * @return JSON mapper builder customizer
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public JsonMapperBuilderCustomizer strictJsonMapperCustomizer() {
        return WebJsonConfiguration::configureJsonMapper;
    }

    /**
     * Configures WebFlux default JSON codecs with the application's strict {@link JsonMapper}.
     *
     * @param jsonMapper application JSON mapper
     * @return WebFlux configurer applying the JSON codecs
     */
    @Bean
    public WebFluxConfigurer strictJsonCodecConfigurer(JsonMapper jsonMapper) {
        return new WebFluxConfigurer() {
            @Override
            public void configureHttpMessageCodecs(ServerCodecConfigurer configurer) {
                configureCodecs(configurer, jsonMapper);
            }
        };
    }

    /**
     * Creates a strict JSON mapper for API payloads, used by the running application and standalone
     * contract tests.
     *
     * @return configured JSON mapper
     */
    public static JsonMapper createJsonMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        configureJsonMapper(builder);
        return builder.build();
    }

    /**
     * Applies strict API payload settings to a mapper builder: unknown properties fail, scalar
     * coercion into text fields is disallowed, and problem details are serialized with the Spring
     * mixin.
     *
     * @param builder mapper builder to configure
     */
    public static void configureJsonMapper(JsonMapper.Builder builder) {
        builder.addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        builder.withCoercionConfig(LogicalType.Textual, config -> config
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Object, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Array, CoercionAction.Fail));
    }

    /**
     * Configures the default WebFlux JSON decoder and encoder with the supplied mapper.
     *
     * @param configurer server codec configurer
     * @param jsonMapper JSON mapper to use for API payloads
     */
    public static void configureCodecs(ServerCodecConfigurer configurer, JsonMapper jsonMapper) {
        configurer.defaultCodecs().jacksonJsonDecoder(new JacksonJsonDecoder(jsonMapper));
        configurer.defaultCodecs().jacksonJsonEncoder(new JacksonJsonEncoder(jsonMapper));
    }
}
