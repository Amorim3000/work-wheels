package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingDeadlines;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingRefusalCode;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.QuotaPolicy;
import pt.ua.workwheels.booking.domain.RefusalClassifier;
import pt.ua.workwheels.booking.domain.VehicleSelector;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.AccountGuard;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;

@Service
public class CreateBooking {
    public record Command(
            String subject,
            UUID organizationId,
            UUID hubId,
            String type,
            String startRaw,
            Integer durationMinutes,
            UUID destinationHubId,
            String idempotencyKey) {}

    public record Result(Booking booking, boolean replayed) {}

    private static final Pattern IDEM_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Duration HORIZON = Duration.ofDays(30);
    private static final long LOCK_TIMEOUT_MS = 5_000L;

    private final BookingStore repository;
    private final AccountGuard accountGuard;
    private final MembershipService memberships;
    private final UseRulesApi useRules;
    private final Hubs hubs;
    private final VehicleTypeCatalogue typeCatalogue;
    private final HubVehicles hubVehicles;
    private final AvailabilityService availabilityService;
    private final MeterRegistry meters;
    private final Clock clock;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readOnlyTx;

    public CreateBooking(
            BookingStore repository,
            AccountGuard accountGuard,
            MembershipService memberships,
            UseRulesApi useRules,
            Hubs hubs,
            VehicleTypeCatalogue typeCatalogue,
            HubVehicles hubVehicles,
            AvailabilityService availabilityService,
            MeterRegistry meters,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.repository = repository;
        this.accountGuard = accountGuard;
        this.memberships = memberships;
        this.useRules = useRules;
        this.hubs = hubs;
        this.typeCatalogue = typeCatalogue;
        this.hubVehicles = hubVehicles;
        this.availabilityService = availabilityService;
        this.meters = meters;
        this.clock = clock;
        this.writeTx = new TransactionTemplate(txManager);
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
        this.readOnlyTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Result create(Command cmd) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        ParsedInput parsed = parseAndValidateSyntax(cmd, now);
        String fingerprint = fingerprint(cmd, parsed);

        // Fast read-only idempotency lookup BEFORE MAX_DURATION, start-in-past, and lockQuota.
        if (cmd.idempotencyKey() != null) {
            Optional<Result> replay =
                    readOnlyTx.execute(status ->
                            lookupReplay(
                                    cmd.organizationId(),
                                    cmd.subject(),
                                    cmd.idempotencyKey(),
                                    fingerprint));
            if (replay != null && replay.isPresent()) {
                return replay.get();
            }
        }

        HubView hub =
                hubs.find(cmd.hubId())
                        .orElseThrow(() ->
                                new BookingNotFoundException("HUB_NOT_FOUND", "Hub not found"));
        if (cmd.destinationHubId() != null && hubs.find(cmd.destinationHubId()).isEmpty()) {
            throw new BookingNotFoundException("HUB_NOT_FOUND", "Destination hub not found");
        }

        Timer.Sample lockSample = Timer.start(meters);
        try {
            Result created =
                    writeTx.execute(status -> executeCreateTx(cmd, parsed, fingerprint, hub, now));
            lockSample.stop(meters.timer("workwheels.booking.lock_wait"));
            meters.counter("workwheels.booking.decisions", "outcome", "ACCEPTED").increment();
            return created;
        } catch (IdempotencyConflictSignal sig) {
            // 23505 on booking_idempotency aborted writeTx; recover in a fresh read-only tx.
            return readOnlyTx.execute(status ->
                    lookupReplay(
                                    cmd.organizationId(),
                                    cmd.subject(),
                                    cmd.idempotencyKey(),
                                    fingerprint)
                            .orElseThrow(IdempotencyKeyReusedException::new));
        } catch (RefusalSignal sig) {
            meters.counter("workwheels.booking.decisions", "outcome", sig.code.name()).increment();
            AvailabilityService.Alternatives alts =
                    availabilityService.computeAlternativesSafe(
                            cmd.organizationId(),
                            sig.departmentId,
                            hub,
                            cmd.type(),
                            parsed.effectiveStart(now),
                            parsed.duration(),
                            sig.code,
                            parsed.startsNow());
            throw new BookingRefusalException(sig.code, refusalDetail(sig.code), alts);
        } catch (BookingValidationException e) {
            meters.counter("workwheels.booking.decisions", "outcome", e.code()).increment();
            throw e;
        } catch (PessimisticLockingFailureException e) {
            meters.counter("workwheels.booking.decisions", "outcome", "BUSY").increment();
            throw e;
        }
    }

    private Result executeCreateTx(
            Command cmd, ParsedInput parsed, String fingerprint, HubView hub, Instant now) {
        repository.setLocalLockTimeoutMillis(LOCK_TIMEOUT_MS);

        // 1. Account FOR SHARE + EMPLOYEE role check
        accountGuard.requireActiveShared(cmd.subject());
        UUID departmentId =
                memberships
                        .bookingDepartmentOf(cmd.subject())
                        .orElseThrow(() ->
                                new AccessDeniedException(
                                        "Caller has no active EMPLOYEE department"));

        // 2. Department quota lock (org FOR SHARE -> dept FOR UPDATE)
        DepartmentQuota quota;
        Set<String> eligibleTypes;
        try {
            quota = useRules.lockQuota(departmentId);
            eligibleTypes = useRules.eligibleTypes(departmentId);
        } catch (DepartmentNotFoundException e) {
            throw new AccessDeniedException("Department not found for caller");
        }

        // 3. Re-read rulesFor(org) INSIDE lockQuota for closed-rule consistency
        UseRules rules =
                useRules.rulesFor(cmd.organizationId())
                        .orElseThrow(() ->
                                new IllegalStateException("Missing use rules for organization"));

        // 4. In-tx idempotency recheck (before MAX_DURATION & start-in-past)
        if (cmd.idempotencyKey() != null) {
            Optional<Result> replay =
                    lookupReplay(
                            cmd.organizationId(), cmd.subject(), cmd.idempotencyKey(), fingerprint);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        // 5. Validate MAX_DURATION & start-in-past under locked rules
        if (parsed.duration().compareTo(rules.maxDuration()) > 0) {
            throw new BookingValidationException(
                    "MAX_DURATION",
                    "Duration exceeds organization maximum",
                    List.of(
                            new BookingValidationException.FieldError(
                                    "durationMinutes",
                                    "Exceeds maximum of " + rules.maxDuration().toMinutes())));
        }
        Instant start = parsed.effectiveStart(now);
        if (!parsed.startsNow() && start.isBefore(now)) {
            throw new BookingValidationException(
                    "VALIDATION_FAILED",
                    "Validation failed",
                    List.of(
                            new BookingValidationException.FieldError(
                                    "start", "must not be in the past")));
        }

        Instant end = start.plus(parsed.duration()).truncatedTo(ChronoUnit.MICROS);
        BookingInterval usageInterval = BookingInterval.of(start, end);
        BookingInterval blockedInterval = BookingInterval.of(start, end.plus(rules.turnaround()));

        // 6. Quota check (peak simultaneity)
        List<BookingInterval> deptIntervals =
                repository.overlappingQuotaIntervals(
                        cmd.organizationId(), departmentId, usageInterval);
        boolean quotaExceeded =
                !QuotaPolicy.admits(deptIntervals, usageInterval, quota.effectiveQuota());
        if (quotaExceeded) {
            throw new RefusalSignal(BookingRefusalCode.QUOTA_EXCEEDED, departmentId);
        }

        // 7. Lock all candidate vehicles ascending in ONE query (A1) + batch telemetry (A7)
        List<CandidateVehicle> lockedCandidates = hubVehicles.lockByIds(hub.id(), cmd.type());
        List<Availability.VehicleFacts> facts =
                availabilityService.toVehicleFacts(
                        cmd.organizationId(), lockedCandidates, blockedInterval, start, true);
        Availability.AssignRequest assignReq =
                new Availability.AssignRequest(
                        cmd.organizationId(),
                        hub.id(),
                        cmd.type(),
                        blockedInterval,
                        start,
                        parsed.startsNow(),
                        rules.minBatteryPercent(),
                        eligibleTypes,
                        Availability.EligibilityMode.LIVE);
        Availability.AssignResult assignResult = Availability.assign(assignReq, facts);

        if (assignResult.ranked().isEmpty()) {
            BookingRefusalCode code = RefusalClassifier.classify(false, assignResult.excluded());
            throw new RefusalSignal(code, departmentId);
        }

        // 8. Insert first available ranked candidate under SAVEPOINT (handles RLS-invisible 23P01)
        Instant noShowDeadline =
                BookingDeadlines.noShowDeadline(start, end, rules.noShow())
                        .truncatedTo(ChronoUnit.MICROS);
        for (VehicleSelector.Candidate candidate : assignResult.ranked()) {
            Booking booking =
                    new Booking(
                            UUID.randomUUID(),
                            cmd.organizationId(),
                            departmentId,
                            cmd.subject(),
                            hub.id(),
                            cmd.destinationHubId(),
                            candidate.id(),
                            candidate.identifier(),
                            cmd.type(),
                            BookingStatus.CONFIRMED,
                            null,
                            start,
                            end,
                            end,
                            blockedInterval.end(),
                            noShowDeadline,
                            rules.version(),
                            (int) rules.maxDuration().toMinutes(),
                            rules.minBatteryPercent(),
                            (int) rules.noShow().toMinutes(),
                            rules.depositAmountCents(),
                            rules.depositCurrency(),
                            cmd.idempotencyKey(),
                            cmd.idempotencyKey() == null ? null : fingerprint,
                            now,
                            null,
                            0L);
            BookingStore.InsertOutcome outcome = repository.insertWithSavepoint(booking);
            if (outcome == BookingStore.InsertOutcome.INSERTED) {
                return new Result(booking, false);
            }
            if (outcome == BookingStore.InsertOutcome.IDEMPOTENCY_CONFLICT) {
                throw new IdempotencyConflictSignal();
            }
            // EXCLUSION_CONFLICT (23P01): count metric if visible in org, then try next candidate
            if (repository.hasVisibleOverlap(candidate.id(), blockedInterval)) {
                meters.counter("workwheels.booking.exclusion_violations").increment();
            }
        }

        meters.counter("workwheels.booking.exclusion_violations").increment();
        throw new RefusalSignal(BookingRefusalCode.OVERLAP, departmentId);
    }

    private Optional<Result> lookupReplay(
            UUID organizationId, String subject, String key, String fingerprint) {
        return repository
                .findByIdempotencyKey(organizationId, subject, key)
                .map(existing -> {
                    if (!fingerprint.equals(existing.requestFingerprint())) {
                        throw new IdempotencyKeyReusedException();
                    }
                    return new Result(existing, true);
                });
    }

    private ParsedInput parseAndValidateSyntax(Command cmd, Instant now) {
        List<BookingValidationException.FieldError> errors = new ArrayList<>();
        if (cmd.hubId() == null) {
            errors.add(new BookingValidationException.FieldError("hubId", "must not be null"));
        }
        if (cmd.type() == null || !typeCatalogue.vehicleTypes().contains(cmd.type())) {
            errors.add(new BookingValidationException.FieldError("type", "unknown vehicle type"));
        }
        if (cmd.durationMinutes() == null || cmd.durationMinutes() < 1) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "durationMinutes", "must be at least 1"));
        }
        if (cmd.idempotencyKey() != null
                && !IDEM_KEY_PATTERN.matcher(cmd.idempotencyKey()).matches()) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "Idempotency-Key", "must match [A-Za-z0-9_-]{1,64}"));
        }

        boolean startsNow = false;
        Instant explicitStart = null;
        if (cmd.startRaw() == null || cmd.startRaw().isBlank()) {
            errors.add(new BookingValidationException.FieldError("start", "must not be blank"));
        } else if ("now".equals(cmd.startRaw())) {
            startsNow = true;
        } else {
            try {
                explicitStart =
                        OffsetDateTime.parse(cmd.startRaw())
                                .toInstant()
                                .truncatedTo(ChronoUnit.MICROS);
                if (explicitStart.isAfter(now.plus(HORIZON))) {
                    errors.add(
                            new BookingValidationException.FieldError(
                                    "start", "must not be more than 30 days in the future"));
                } else if (cmd.idempotencyKey() == null && explicitStart.isBefore(now)) {
                    errors.add(
                            new BookingValidationException.FieldError(
                                    "start", "must not be in the past"));
                }
            } catch (DateTimeParseException e) {
                errors.add(
                        new BookingValidationException.FieldError(
                                "start", "must be 'now' or ISO-8601 instant with offset"));
            }
        }

        if (!errors.isEmpty()) {
            throw new BookingValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        return new ParsedInput(startsNow, explicitStart, Duration.ofMinutes(cmd.durationMinutes()));
    }

    private static String fingerprint(Command cmd, ParsedInput parsed) {
        String canonical =
                "POST /api/v1/bookings|"
                        + cmd.hubId()
                        + "|"
                        + cmd.type()
                        + "|"
                        + (parsed.startsNow() ? "now" : parsed.explicitStart())
                        + "|"
                        + cmd.durationMinutes()
                        + "|"
                        + cmd.destinationHubId();
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String refusalDetail(BookingRefusalCode code) {
        return switch (code) {
            case QUOTA_EXCEEDED -> "Department quota exceeded for the requested interval";
            case OVERLAP -> "No vehicle available due to overlapping booking interval";
            case VEHICLE_UNAVAILABLE -> "No eligible vehicle available at the requested hub";
        };
    }

    private record ParsedInput(boolean startsNow, Instant explicitStart, Duration duration) {
        Instant effectiveStart(Instant now) {
            return startsNow ? now : explicitStart;
        }
    }

    private static final class RefusalSignal extends RuntimeException {
        final BookingRefusalCode code;
        final UUID departmentId;

        RefusalSignal(BookingRefusalCode code, UUID departmentId) {
            this.code = code;
            this.departmentId = departmentId;
        }
    }

    private static final class IdempotencyConflictSignal extends RuntimeException {}
}
