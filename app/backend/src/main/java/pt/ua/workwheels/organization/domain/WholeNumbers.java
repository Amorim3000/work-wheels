package pt.ua.workwheels.organization.domain;

import java.math.BigDecimal;
import java.util.Optional;

/** Reads a request number as a whole {@code int}, or nothing when it is not one. */
final class WholeNumbers {
    private WholeNumbers() {}

    static Optional<Integer> of(BigDecimal value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(value.stripTrailingZeros().intValueExact());
        } catch (ArithmeticException e) {
            return Optional.empty();
        }
    }
}
