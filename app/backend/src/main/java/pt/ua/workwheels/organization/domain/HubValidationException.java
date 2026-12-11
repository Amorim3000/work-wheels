package pt.ua.workwheels.organization.domain;

import java.util.List;

/** Invalid hub input: every invalid field at once (FR-003, 422 {@code VALIDATION_FAILED}). */
public class HubValidationException extends RuntimeException {
    private final transient List<FieldError> fields;

    public HubValidationException(List<FieldError> fields) {
        super("Hub data is invalid");
        this.fields = List.copyOf(fields);
    }

    public List<FieldError> fields() {
        return fields;
    }
}
