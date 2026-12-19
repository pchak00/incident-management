package com.incidentplatform.api;

import com.incidentplatform.application.incident.IncidentAuthorization;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

@Configuration(proxyBeanMethods = false)
@Profile("local-management")
class LocalManagementConfiguration implements
        WebServerFactoryCustomizer<ConfigurableServletWebServerFactory>, WebMvcConfigurer, Ordered {
    private final IncidentAuthorization incidentAuthorization;

    LocalManagementConfiguration(IncidentAuthorization incidentAuthorization) {
        this.incidentAuthorization = incidentAuthorization;
    }

    @Bean
    JsonMapperBuilderCustomizer rejectNonTextScalarsForStrings() {
        return builder -> builder.withCoercionConfig(LogicalType.Textual, config -> config
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail));
    }

    @Override
    public void customize(ConfigurableServletWebServerFactory factory) {
        try {
            factory.setAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        } catch (UnknownHostException ex) {
            throw new IllegalStateException("Could not configure the local management address.", ex);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new LocalRequestInterceptor())
                .addPathPatterns("/api/services", "/api/services/**", "/api/engineers", "/api/engineers/**",
                        "/api/incidents", "/api/incidents/**");
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (request.getMethod().equals("POST") || request.getMethod().equals("PUT")) {
                    incidentAuthorization.requireCallerId();
                }
                return true;
            }
        }).addPathPatterns("/api/incidents/{id}/acknowledge", "/api/incidents/{id}/assign",
                "/api/incidents/{id}/resolve", "/api/incidents/{id}/report");
    }

    private static class LocalRequestInterceptor implements HandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            String host = request.getServerName();
            String origin = request.getHeader(HttpHeaders.ORIGIN);
            if (!("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host))
                    || (origin != null && !sameOrigin(origin, request))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Use the local management origin.");
            }
            return true;
        }

        private boolean sameOrigin(String value, HttpServletRequest request) {
            try {
                URI origin = URI.create(value);
                int port = origin.getPort() == -1 ? ("https".equalsIgnoreCase(origin.getScheme()) ? 443 : 80)
                        : origin.getPort();
                return request.getServerName().equalsIgnoreCase(origin.getHost())
                        && request.getScheme().equalsIgnoreCase(origin.getScheme())
                        && request.getServerPort() == port;
            } catch (IllegalArgumentException ex) {
                return false;
            }
        }
    }
}
