package pt.ua.workwheels.fleet.domain;

import java.util.List;

public class VehicleValidationException extends RuntimeException {
    private final List<FieldError> fields;

    public VehicleValidationException(List<FieldError> fields) {
        super("Vehicle validation failed: " + fields);
        this.fields = List.copyOf(fields);
    }

    public List<FieldError> fields() {
        return fields;
    }
}
