package pt.ua.workwheels.billing.api;

import java.util.UUID;

public record DepositRequest(
        UUID tripId, UUID organizationId, UUID departmentId, long amountCents, String currency) {}
