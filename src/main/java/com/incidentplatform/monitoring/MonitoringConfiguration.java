package com.incidentplatform.monitoring;

import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.monitoring.HealthCheckResultProcessor;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.net.InetAddress;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "incident.monitoring", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(MonitoringProperties.class)
@EnableScheduling
class MonitoringConfiguration {
    @Bean(destroyMethod = "close")
    HealthCheckClient healthCheckClient(MonitoringProperties properties) {
        var policy = new EndpointPolicy(properties.allowedEndpoints(), properties.trustedInternalEndpoints());
        return new HealthCheckClient(properties, policy, InetAddress::getAllByName);
    }

    @Bean(destroyMethod = "close")
    @DependsOn("healthCheckClient")
    MonitoringExecutor monitoringExecutor(MonitoringProperties properties, MeterRegistry registry) {
        var executor = new MonitoringExecutor(properties.workers(), properties.requestDeadline().plusSeconds(1));
        registry.gauge("incident.monitoring.workers.active", executor, MonitoringExecutor::activeCount);
        return executor;
    }

    @Bean
    HealthCheckScheduler healthCheckScheduler(ServiceRepository services, HealthCheckClient client,
                                              HealthCheckResultProcessor processor, MonitoringExecutor executor,
                                              MeterRegistry registry) {
        return new HealthCheckScheduler(services, client, processor, executor, registry, Clock.systemUTC());
    }
}
