package pt.ua.workwheels.organization.domain;

import java.util.List;

/**
 * Malformed or out-of-domain input for quotas, rules or restrictions: every invalid field at once
 * (422 {@code VALIDATION_FAILED}, XD-14). Nothing was changed.
 */
public class UseRulesValidationException extends RuntimeException {
    private final transient List<FieldError> fields;

    public UseRulesValidationException(List<FieldError> fields) {
        super("Rules of use input is invalid");
        this.fields = List.copyOf(fields);
    }

    public static UseRulesValidationException of(String field, String message) {
        return new UseRulesValidationException(List.of(new FieldError(field, message)));
    }

    public List<FieldError> fields() {
        return fields;
    }
}
