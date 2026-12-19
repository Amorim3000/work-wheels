package pt.ua.workwheels.billing.api;

import java.util.UUID;

public record HoldClaim(UUID entryId, UUID leaseOwner) {}
