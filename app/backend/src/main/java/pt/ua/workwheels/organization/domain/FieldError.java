package pt.ua.workwheels.organization.domain;

/** One invalid input field, reported in the 422 {@code fields} list (ADR 0016, XD-14). */
public record FieldError(String field, String message) {}
