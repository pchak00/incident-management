package com.incidentplatform.application.auth;

import com.incidentplatform.application.ManagementException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class BcryptPasswords implements PasswordEncoder {
    private static final int BYTE_LIMIT = 72;
    private final PasswordEncoder bcrypt = new BCryptPasswordEncoder();

    @Override
    public String encode(CharSequence rawPassword) {
        if (!fits(rawPassword) || Character.codePointCount(rawPassword, 0, rawPassword.length()) < 12) {
            throw ManagementException.invalidInput("Password must have at least 12 characters and at most 72 UTF-8 bytes.");
        }
        return bcrypt.encode(rawPassword);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        return fits(rawPassword) && bcrypt.matches(rawPassword, encodedPassword);
    }

    private static boolean fits(CharSequence value) {
        return value != null && value.length() <= BYTE_LIMIT
                && StandardCharsets.UTF_8.newEncoder().canEncode(value)
                && value.toString().getBytes(StandardCharsets.UTF_8).length <= BYTE_LIMIT;
    }
}
