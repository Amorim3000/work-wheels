package pt.ua.workwheels.fleet.adapter.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import pt.ua.workwheels.fleet.domain.FieldError;

@JsonInclude(JsonInclude.Include.NON_NULL)
record ErrorResponse(String code, String message, List<FieldError> fields) {
    ErrorResponse(String code, String message) {
        this(code, message, null);
    }
}
