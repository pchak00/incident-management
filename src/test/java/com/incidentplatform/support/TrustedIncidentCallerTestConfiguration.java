package com.incidentplatform.support;

import com.incidentplatform.application.incident.IncidentCaller;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.OptionalLong;

@TestConfiguration(proxyBeanMethods = false)
public class TrustedIncidentCallerTestConfiguration {
    @Bean
    public TestCaller testIncidentCaller() {
        return new TestCaller();
    }

    public static final class TestCaller implements IncidentCaller {
        private final ThreadLocal<Long> identity = new ThreadLocal<>();

        @Override
        public OptionalLong currentEngineerId() {
            Long id = identity.get();
            return id == null ? OptionalLong.empty() : OptionalLong.of(id);
        }

        public Scope as(long id) {
            Long previous = identity.get();
            identity.set(id);
            return () -> {
                if (previous == null) {
                    identity.remove();
                } else {
                    identity.set(previous);
                }
            };
        }
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
