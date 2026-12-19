package com.incidentplatform.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BootstrapPasswordFileTest {
    @TempDir Path directory;

    @Test
    void readsOnlyProtectedRegularFilesAndPreservesPasswordSpaces() throws Exception {
        var file = directory.resolve("secret");
        String generated = " " + UUID.randomUUID() + " ";
        Files.writeString(file, generated + "\r\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        assertThat(generated.equals(BootstrapConfiguration.readPassword(file))).isTrue();

        var link = directory.resolve("linked");
        Files.createSymbolicLink(link, file);
        assertThatThrownBy(() -> BootstrapConfiguration.readPassword(link)).isInstanceOf(IllegalStateException.class);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        assertThatThrownBy(() -> BootstrapConfiguration.readPassword(file)).isInstanceOf(IllegalStateException.class);
    }
}
