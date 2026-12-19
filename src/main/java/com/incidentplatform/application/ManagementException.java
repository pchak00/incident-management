package com.incidentplatform.application;

public final class ManagementException extends RuntimeException {
    public enum Kind { INVALID_INPUT, NOT_FOUND, DUPLICATE_EMAIL }

    private final Kind kind;

    private ManagementException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public static ManagementException invalidInput(String message) {
        return new ManagementException(Kind.INVALID_INPUT, message);
    }

    public static ManagementException notFound(String resource) {
        return new ManagementException(Kind.NOT_FOUND, resource + " was not found.");
    }

    public static ManagementException duplicateEmail() {
        return new ManagementException(Kind.DUPLICATE_EMAIL, "An engineer with that email already exists.");
    }
}
