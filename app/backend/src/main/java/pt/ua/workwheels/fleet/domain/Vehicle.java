package pt.ua.workwheels.fleet.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Vehicle aggregate. Pure domain: no Spring, JPA or MQTT. Edits only ever touch type and
 * attributes; state, active flag and organization are carried over unchanged, so a metadata edit
 * cannot erase them. {@code active} (ADR 0013) is independent of {@code state}; there is no
 * activation operation yet (own story). Identifiers are trimmed here and unique case-insensitively
 * (database index on lower(identifier), PROPOSED H6).
 */
public record Vehicle(
        UUID id,
        String identifier,
        VehicleType type,
        VehicleState state,
        boolean active,
        Map<String, String> attributes,
        UUID organizationId,
        UUID currentHubId,
        Long version) {
    static final Pattern IDENTIFIER_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*$");
    static final Pattern ATTRIBUTE_KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{0,31}$");
    static final String REQUIRED_ATTRIBUTE = "model";
    static final int MAX_ATTRIBUTES = 20;

    public Vehicle {
        attributes = Map.copyOf(attributes);
    }

    /**
     * New vehicles are AVAILABLE (approved US05 AC1), inactive (ADR 0013) and unallocated; the type
     * arrives as text and is validated here.
     */
    public static Vehicle register(
            String rawIdentifier, String type, Map<String, String> attributes) {
        String identifier = rawIdentifier == null ? null : rawIdentifier.trim();
        List<FieldError> errors = new ArrayList<>();
        if (identifier == null || identifier.isEmpty()) {
            errors.add(new FieldError("identifier", "is required"));
        } else if (identifier.length() < 3
                || identifier.length() > 64
                || !IDENTIFIER_PATTERN.matcher(identifier).matches()) {
            errors.add(
                    new FieldError(
                            "identifier",
                            "must be 3 to 64 characters: letters, digits, '.', '_' or '-', starting with a letter or digit"));
        }
        VehicleType parsed = validateTypeAndAttributes(type, attributes, errors);
        if (!errors.isEmpty()) {
            throw new VehicleValidationException(errors);
        }
        return new Vehicle(
                UUID.randomUUID(),
                identifier,
                parsed,
                VehicleState.AVAILABLE,
                false,
                attributes,
                null,
                null,
                null);
    }

    /**
     * Full replace of type and attributes. A null identifier is accepted (omitted); a different one
     * is rejected. The version is mandatory (PROPOSED H13). Order: validation (422), then retired
     * (409), stale version (409), type lock (409).
     */
    public Vehicle edit(
            String requestedIdentifier,
            String requestedType,
            Map<String, String> requestedAttributes,
            Long expectedVersion) {
        List<FieldError> errors = new ArrayList<>();
        if (requestedIdentifier != null
                && !requestedIdentifier.trim().equalsIgnoreCase(identifier)) {
            errors.add(new FieldError("identifier", "cannot be changed"));
        }
        if (expectedVersion == null) {
            errors.add(new FieldError("version", "is required"));
        }
        VehicleType parsed = validateTypeAndAttributes(requestedType, requestedAttributes, errors);
        if (!errors.isEmpty()) {
            throw new VehicleValidationException(errors);
        }
        if (state == VehicleState.RETIRED) {
            throw new VehicleNotEditableException();
        }
        if (!expectedVersion.equals(version)) {
            throw new VehicleVersionConflictException();
        }
        if (parsed != type && state != VehicleState.AVAILABLE) {
            throw new VehicleTypeLockedException();
        }
        return new Vehicle(
                id,
                identifier,
                parsed,
                state,
                active,
                requestedAttributes,
                organizationId,
                currentHubId,
                version);
    }

    /**
     * Allocation to an organization (US01); nothing else changes. A vehicle at a hub must leave it
     * before its allocation changes (I3: its hub belongs to its organization, XD-13).
     */
    public Vehicle allocatedTo(UUID organization) {
        if (currentHubId != null && !java.util.Objects.equals(organization, organizationId)) {
            throw new IllegalStateException("A vehicle at a hub cannot change organization");
        }
        return new Vehicle(
                id,
                identifier,
                type,
                state,
                active,
                attributes,
                organization,
                currentHubId,
                version);
    }

    /**
     * Initial placement preconditions (FR-010, XD-13): allocated, at the operator's location (no
     * current hub) and not in a trip. The relocation-transit guard is added by WW-33 with its
     * column.
     */
    public boolean placeableFromOperatorLocation() {
        return organizationId != null && currentHubId == null && state != VehicleState.IN_USE;
    }

    /**
     * Parks the vehicle at a hub. Capacity (BR11) and the hub's organization are checked by the
     * caller under the hub lock; here only the invariants of the vehicle itself.
     */
    public Vehicle atHub(UUID hubId) {
        if (hubId == null) {
            throw new IllegalArgumentException("A hub id is required");
        }
        if (organizationId == null) {
            throw new IllegalStateException("An unallocated vehicle cannot be at a hub");
        }
        if (currentHubId != null && !currentHubId.equals(hubId)) {
            throw new IllegalStateException("The vehicle is already at another hub");
        }
        return new Vehicle(
                id, identifier, type, state, active, attributes, organizationId, hubId, version);
    }

    /** Leaves the current hub (trip start, relocation start); no capacity check is needed. */
    public Vehicle withoutHub() {
        return new Vehicle(
                id, identifier, type, state, active, attributes, organizationId, null, version);
    }

    /**
     * Seed-only activation (WW-105 FR-019, Reviewer decision D-WW105-21): the product activation
     * operation is WW-91's; nothing but the synthetic seed calls this.
     */
    public Vehicle activatedForSeed() {
        return new Vehicle(
                id,
                identifier,
                type,
                state,
                true,
                attributes,
                organizationId,
                currentHubId,
                version);
    }

    /**
     * Idempotent: AVAILABLE, RESERVED and IN_USE become MAINTENANCE; MAINTENANCE and RETIRED stay
     * as they are.
     */
    public Vehicle markUnderMaintenance() {
        if (state == VehicleState.MAINTENANCE || state == VehicleState.RETIRED) {
            return this;
        }
        return new Vehicle(
                id,
                identifier,
                type,
                VehicleState.MAINTENANCE,
                active,
                attributes,
                organizationId,
                currentHubId,
                version);
    }

    /**
     * WW-35 (BR18): MAINTENANCE becomes AVAILABLE; every other state stays as it is, so a retired
     * vehicle stays retired. The active flag is never changed (ADR 0013): an inactive vehicle
     * becomes available but stays inactive. Whether anything still blocks the vehicle is decided by
     * the caller, not here.
     */
    public Vehicle releaseFromMaintenance() {
        if (state != VehicleState.MAINTENANCE) {
            return this;
        }
        return new Vehicle(
                id,
                identifier,
                type,
                VehicleState.AVAILABLE,
                active,
                attributes,
                organizationId,
                currentHubId,
                version);
    }

    private static VehicleType validateTypeAndAttributes(
            String type, Map<String, String> attributes, List<FieldError> errors) {
        VehicleType parsed = null;
        if (type == null || type.isEmpty()) {
            errors.add(new FieldError("type", "is required"));
        } else {
            try {
                parsed = VehicleType.valueOf(type);
            } catch (IllegalArgumentException e) {
                errors.add(
                        new FieldError("type", "must be one of " + List.of(VehicleType.values())));
            }
        }
        Map<String, String> attrs = attributes == null ? Map.of() : attributes;
        if (attrs.size() > MAX_ATTRIBUTES) {
            errors.add(
                    new FieldError(
                            "attributes", "must have at most " + MAX_ATTRIBUTES + " entries"));
        }
        String model = attrs.get(REQUIRED_ATTRIBUTE);
        if (model == null || model.isBlank()) {
            errors.add(new FieldError("attributes." + REQUIRED_ATTRIBUTE, "is required"));
        } else if (model.length() > 80) {
            errors.add(
                    new FieldError(
                            "attributes." + REQUIRED_ATTRIBUTE, "must be at most 80 characters"));
        }
        attrs.forEach((key, value) -> {
            if (key == null || !ATTRIBUTE_KEY_PATTERN.matcher(key).matches()) {
                errors.add(
                        new FieldError(
                                "attributes." + key, "name must match [a-z][a-z0-9_]{0,31}"));
            } else if (!REQUIRED_ATTRIBUTE.equals(key) && (value == null || value.length() > 120)) {
                errors.add(
                        new FieldError(
                                "attributes." + key, "must be a string of at most 120 characters"));
            }
        });
        return parsed;
    }
}
