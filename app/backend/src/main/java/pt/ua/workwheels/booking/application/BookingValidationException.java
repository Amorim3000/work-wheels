package pt.ua.workwheels.booking.application;

import java.util.List;

public class BookingValidationException extends RuntimeException {
    public record FieldError(String field, String message) {}

    private final String code;
    private final List<FieldError> fields;

    public BookingValidationException(String code, String detail, List<FieldError> fields) {
        super(detail);
        this.code = code;
        this.fields = List.copyOf(fields);
    }

    public String code() {
        return code;
    }

    public List<FieldError> fields() {
        return fields;
    }
}
