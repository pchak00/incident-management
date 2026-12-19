package com.incidentplatform.security;

import com.incidentplatform.application.auth.InitialAdministrator;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "incident.bootstrap", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(BootstrapConfiguration.Settings.class)
class BootstrapConfiguration {
    @Bean
    ApplicationRunner bootstrapAdministrator(Settings settings, InitialAdministrator administrator) {
        return arguments -> administrator.create(settings.existingEngineerId(), settings.email(),
                settings.name(), settings.position(), readPassword(settings.passwordFile()));
    }

    static String readPassword(Path path) {
        if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Bootstrap requires a protected regular password file.");
        }
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
            if (!Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE).containsAll(permissions)
                    || !permissions.contains(PosixFilePermission.OWNER_READ)) {
                throw new IllegalStateException("Bootstrap password file must have mode 0400 or 0600.");
            }
            try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = input.readNBytes(75);
                try {
                    int length = bytes.length;
                    if (length > 0 && bytes[length - 1] == '\n') {
                        length--;
                        if (length > 0 && bytes[length - 1] == '\r') {
                            length--;
                        }
                    }
                    if (length > 72) {
                        throw new IllegalStateException("Bootstrap password exceeds 72 UTF-8 bytes.");
                    }
                    return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, length)).toString();
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
            }
        } catch (IOException | UnsupportedOperationException ex) {
            throw new IllegalStateException("Bootstrap password file could not be read securely.");
        }
    }

    @ConfigurationProperties("incident.bootstrap")
    record Settings(Long existingEngineerId, String email, String name, String position, Path passwordFile) {
        @Override
        public String toString() {
            return "Bootstrap settings";
        }
    }
}
