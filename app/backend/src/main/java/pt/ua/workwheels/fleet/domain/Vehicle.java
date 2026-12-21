package pt.ua.workwheels.fleet.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import pt.ua.workwheels.fleet.api.RelocationOutcome;

/**
 * Vehicle aggregate. Pure domain: no Spring, JPA or MQTT. Edits only ever touch type and
 * attributes; state, active flag and organization are carried over unchanged, so a metadata edit
 * cannot erase them. {@code active} (ADR 0013) is independent of {@code state}: the lifecycle
 * operations (WW-91) never make an unavailable vehicle available. Identifiers are trimmed here and
 * unique case-insensitively (database index on lower(identifier), PROPOSED H6).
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
        UUID relocatingToHubId,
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
                relocatingToHubId,
                version);
    }

    /**
     * Allocation to an organization (US01); nothing else changes. A vehicle at a hub must leave it
     * before its allocation changes (I3: its hub belongs to its organization, XD-13).
     */
    public Vehicle allocatedTo(UUID organization) {
        if ((currentHubId != null || relocatingToHubId != null)
                && !java.util.Objects.equals(organization, organizationId)) {
            throw new IllegalStateException(
                    "A vehicle at a hub or in relocation cannot change organization");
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
                relocatingToHubId,
                version);
    }

    /**
     * WW-13 (FR-004): in the operator's pool and {@code AVAILABLE}, whatever its {@code active}
     * flag. Unresolved tickets (FR-014) are maintenance's answer, asked separately.
     */
    public boolean eligibleForAllocation() {
        return organizationId == null && state == VehicleState.AVAILABLE;
    }

    /**
     * WW-91 (FR-001, FR-002): sets the flag and nothing else. A repeat returns this instance, as
     * every lifecycle operation that has nothing to change.
     */
    public Vehicle activate(Long expectedVersion) {
        requireOperable(expectedVersion);
        return active ? this : withLifecycle(state, true);
    }

    /** FR-003: clears the flag; a vehicle in use is refused (P1/B). */
    public Vehicle deactivate(Long expectedVersion) {
        requireOperable(expectedVersion);
        if (!active) {
            return this;
        }
        if (state == VehicleState.IN_USE) {
            throw conflict();
        }
        return withLifecycle(state, false);
    }

    /**
     * FR-006: terminal, inactive, and nothing else: the vehicle stays allocated and at its hub
     * until its removal is confirmed (XD-12).
     */
    public Vehicle retire(Long expectedVersion) {
        requireOperable(expectedVersion);
        if (state == VehicleState.RESERVED || state == VehicleState.IN_USE) {
            throw conflict();
        }
        return withLifecycle(VehicleState.RETIRED, false);
    }

    /**
     * FR-006a: a retired vehicle that physically left loses its organization and hub. Order:
     * validation, no-op, not retired, stale version.
     */
    public Vehicle confirmRemoval(Long expectedVersion) {
        requireVersion(expectedVersion);
        if (organizationId == null
                && currentHubId == null
                && relocatingToHubId == null
                && state == VehicleState.RETIRED) {
            return this;
        }
        if (state != VehicleState.RETIRED) {
            throw conflict();
        }
        if (!expectedVersion.equals(version)) {
            throw new VehicleVersionConflictException();
        }
        return new Vehicle(
                id, identifier, type, state, active, attributes, null, null, null, version);
    }

    /** Order (contract C1): validation, retired, stale version; then no-op and state guard. */
    private void requireOperable(Long expectedVersion) {
        requireVersion(expectedVersion);
        if (state == VehicleState.RETIRED) {
            throw conflict();
        }
        if (!expectedVersion.equals(version)) {
            throw new VehicleVersionConflictException();
        }
    }

    private static void requireVersion(Long expectedVersion) {
        if (expectedVersion == null) {
            throw new VehicleValidationException(List.of(new FieldError("version", "is required")));
        }
    }

    private VehicleLifecycleConflictException conflict() {
        return new VehicleLifecycleConflictException(state, active);
    }

    private Vehicle withLifecycle(VehicleState newState, boolean newActive) {
        return new Vehicle(
                id,
                identifier,
                type,
                newState,
                newActive,
                attributes,
                organizationId,
                currentHubId,
                relocatingToHubId,
                version);
    }

    /** Reserves an eligible allocated vehicle when a confirmed booking window opens. */
    public Vehicle reserve() {
        if (state == VehicleState.RESERVED) return this;
        if (!active
                || organizationId == null
                || currentHubId == null
                || relocatingToHubId != null
                || state != VehicleState.AVAILABLE) {
            throw new IllegalStateException("vehicle cannot be reserved");
        }
        return withLifecycle(VehicleState.RESERVED, active);
    }

    /** Releases a reservation after cancellation, reassignment, or no-show. */
    public Vehicle releaseReservation() {
        if (state != VehicleState.RESERVED) return this;
        return withLifecycle(VehicleState.AVAILABLE, active);
    }

    /** Starts a trip from a reserved vehicle and clears its current hub (D-05). */
    public Vehicle leaveHubForTrip() {
        if ((state != VehicleState.RESERVED && state != VehicleState.AVAILABLE)
                || !active
                || organizationId == null
                || currentHubId == null
                || relocatingToHubId != null) {
            throw new IllegalStateException("vehicle is not reserved at a hub");
        }
        return new Vehicle(
                id,
                identifier,
                type,
                VehicleState.IN_USE,
                active,
                attributes,
                organizationId,
                null,
                null,
                version);
    }

    /**
     * WW-118 FR-010: an overdue trip closed by the operator. The vehicle is with the operator, not
     * at a hub: it goes to MAINTENANCE with no hub and no relocation, keeping its organization and
     * active flag. Repeating it on a recovered vehicle changes nothing.
     */
    public Vehicle recoveredFromTrip() {
        if ((state != VehicleState.IN_USE && state != VehicleState.MAINTENANCE)
                || organizationId == null
                || currentHubId != null
                || relocatingToHubId != null) {
            throw new IllegalStateException("vehicle is not away on a trip");
        }
        if (state == VehicleState.MAINTENANCE) return this;
        return new Vehicle(
                id,
                identifier,
                type,
                VehicleState.MAINTENANCE,
                active,
                attributes,
                organizationId,
                null,
                null,
                version);
    }

    /** Parks a returned vehicle; a blocker takes precedence over its previous in-use state. */
    public Vehicle returnedToHub(UUID hubId, boolean blocked) {
        if ((state != VehicleState.IN_USE && state != VehicleState.MAINTENANCE)
                || !active
                || organizationId == null
                || currentHubId != null
                || relocatingToHubId != null) {
            throw new IllegalStateException("vehicle is not in a trip");
        }
        return new Vehicle(
                id,
                identifier,
                type,
                blocked || state == VehicleState.MAINTENANCE
                        ? VehicleState.MAINTENANCE
                        : VehicleState.AVAILABLE,
                active,
                attributes,
                organizationId,
                hubId,
                null,
                version);
    }

    /**
     * Initial placement preconditions (FR-010, XD-13): allocated, at the operator's location (no
     * current hub, and not being relocated, WW-33) and not in a trip.
     */
    public boolean placeableFromOperatorLocation() {
        return organizationId != null
                && currentHubId == null
                && relocatingToHubId == null
                && state != VehicleState.IN_USE
                && state != VehicleState.RETIRED;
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
        if (relocatingToHubId != null) {
            throw new IllegalStateException("The vehicle is being relocated");
        }
        return new Vehicle(
                id,
                identifier,
                type,
                state,
                active,
                attributes,
                organizationId,
                hubId,
                relocatingToHubId,
                version);
    }

    /**
     * WW-33 (FR-004, FR-005): why this vehicle cannot be relocated from that hub now, or empty. The
     * organizations are those of the two hubs.
     */
    public Optional<RelocationOutcome> relocationRefusal(
            UUID originHubId, UUID originOrganization, UUID destinationOrganization) {
        if (state == VehicleState.IN_USE) {
            return Optional.of(RelocationOutcome.VEHICLE_IN_TRIP);
        }
        if (state != VehicleState.AVAILABLE) {
            return Optional.of(RelocationOutcome.VEHICLE_NOT_RELOCATABLE);
        }
        if (organizationId == null
                || !organizationId.equals(originOrganization)
                || !organizationId.equals(destinationOrganization)) {
            return Optional.of(RelocationOutcome.HUB_NOT_IN_VEHICLE_ORGANIZATION);
        }
        if (!originHubId.equals(currentHubId)) {
            return Optional.of(RelocationOutcome.ORIGIN_MISMATCH);
        }
        return Optional.empty();
    }

    /** WW-33: in transit to {@code destinationHubId}: at no hub, and marked as such. */
    public Vehicle startingRelocation(UUID destinationHubId) {
        if (currentHubId == null || destinationHubId == null) {
            throw new IllegalStateException("Only a vehicle at a hub can start a relocation");
        }
        return new Vehicle(
                id,
                identifier,
                type,
                state,
                active,
                attributes,
                organizationId,
                null,
                destinationHubId,
                version);
    }

    /**
     * WW-33: the vehicle in transit reaches the destination its marker names, whatever happened to
     * its state meanwhile. Capacity (BR11) is checked by the caller under the hub lock.
     */
    public Vehicle arrivedAt(UUID hubId) {
        if (relocatingToHubId == null || !relocatingToHubId.equals(hubId)) {
            throw new IllegalStateException("The vehicle is not being relocated to that hub");
        }
        return new Vehicle(
                id,
                identifier,
                type,
                state,
                active,
                attributes,
                organizationId,
                hubId,
                null,
                version);
    }

    /** Leaves the current hub (trip start); no capacity check is needed. */
    public Vehicle withoutHub() {
        return new Vehicle(
                id,
                identifier,
                type,
                state,
                active,
                attributes,
                organizationId,
                null,
                relocatingToHubId,
                version);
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
                relocatingToHubId,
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
                relocatingToHubId,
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
                relocatingToHubId,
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
