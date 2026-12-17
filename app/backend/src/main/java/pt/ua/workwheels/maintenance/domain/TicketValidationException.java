package pt.ua.workwheels.maintenance.domain;

import java.util.List;

public class TicketValidationException extends RuntimeException {
    private final List<FieldError> fields;

    public TicketValidationException(List<FieldError> fields) {
        super("Ticket validation failed: " + fields);
        this.fields = List.copyOf(fields);
    }

    public List<FieldError> fields() {
        return fields;
    }
}
