package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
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
import pt.ua.workwheels.booking.domain.BookingRequestPolicy;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.QuotaPolicy;
import pt.ua.workwheels.booking.domain.RefusalClassifier;
import pt.ua.workwheels.booking.domain.VehicleSelector;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.AccountGuard;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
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
    private static final long LOCK_TIMEOUT_MS = 5_000L;

    private final BookingStore repository;
    private final AccountGuard accountGuard;
    private final MembershipService memberships;
    private final UseRulesApi useRules;
    private final DepartmentQuotaQuery quotaQuery;
    private final Hubs hubs;
    private final VehicleTypeCatalogue typeCatalogue;
    private final HubVehicles hubVehicles;
    private final AvailabilityService availabilityService;
    private final MeterRegistry meters;
    private final Clock clock;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readOnlyTx;
    private final TransactionTemplate admissionProbeTx;

    public CreateBooking(
            BookingStore repository,
            AccountGuard accountGuard,
            MembershipService memberships,
            UseRulesApi useRules,
            DepartmentQuotaQuery quotaQuery,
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
        this.quotaQuery = quotaQuery;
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
        this.admissionProbeTx = new TransactionTemplate(txManager);
        this.admissionProbeTx.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.admissionProbeTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public Result create(Command cmd) {
        return create(cmd, "POST /api/v1/bookings");
    }

    /** The idempotency fingerprint covers the route, so one key cannot serve two operations. */
    public Result create(Command cmd, String route) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        BookingRequestPolicy.Request parsed = parseAndValidateSyntax(cmd, now);
        String fingerprint = fingerprint(cmd, parsed, route);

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
            // A stable snapshot can safely reject requests whose quota is already full, before
            // they queue behind the department writer lock. Requests that might fit still enter
            // the authoritative locked transaction and re-check against its current state.
            if (cmd.idempotencyKey() == null) {
                RefusalSignal snapshotRefusal = quotaAlreadyFull(cmd, parsed, now);
                if (snapshotRefusal != null) {
                    throw snapshotRefusal;
                }
            }
            Result created =
                    writeTx.execute(status -> executeCreateTx(cmd, parsed, fingerprint, hub, now));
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
                            parsed.startsImmediatelyAt(now));
            throw new BookingRefusalException(sig.code, refusalDetail(sig.code), alts);
        } catch (BookingValidationException e) {
            meters.counter("workwheels.booking.decisions", "outcome", e.code()).increment();
            throw e;
        } catch (PessimisticLockingFailureException e) {
            meters.counter("workwheels.booking.decisions", "outcome", "BUSY").increment();
            throw e;
        } finally {
            lockSample.stop(meters.timer("workwheels.booking.lock_wait"));
        }
    }

    private Result executeCreateTx(
            Command cmd,
            BookingRequestPolicy.Request parsed,
            String fingerprint,
            HubView hub,
            Instant now) {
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
        try {
            quota = useRules.lockQuota(departmentId);
        } catch (DepartmentNotFoundException e) {
            throw departmentAccessDenied();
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
        validateRequest(parsed, rules.maxDuration(), now);
        Instant start = parsed.effectiveStart(now);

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
                        parsed.startsImmediatelyAt(now),
                        rules.minBatteryPercent(),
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

    private RefusalSignal quotaAlreadyFull(
            Command cmd, BookingRequestPolicy.Request parsed, Instant now) {
        return admissionProbeTx.execute(status -> {
            repository.setLocalLockTimeoutMillis(LOCK_TIMEOUT_MS);
            accountGuard.requireActiveShared(cmd.subject());
            UUID departmentId =
                    memberships
                            .bookingDepartmentOf(cmd.subject())
                            .orElseThrow(() ->
                                    new AccessDeniedException(
                                            "Caller has no active EMPLOYEE department"));
            UseRules rules =
                    useRules.rulesFor(cmd.organizationId())
                            .orElseThrow(() -> new AccessDeniedException("Organization not found"));
            validateRequest(parsed, rules.maxDuration(), now);
            DepartmentQuota quota =
                    quotaQuery
                            .quotaOf(departmentId)
                            .orElseThrow(CreateBooking::departmentAccessDenied);
            Instant start = parsed.effectiveStart(now);
            BookingInterval usage = BookingInterval.of(start, start.plus(parsed.duration()));
            List<BookingInterval> existing =
                    repository.overlappingQuotaIntervals(cmd.organizationId(), departmentId, usage);
            return QuotaPolicy.admits(existing, usage, quota.effectiveQuota())
                    ? null
                    : new RefusalSignal(BookingRefusalCode.QUOTA_EXCEEDED, departmentId);
        });
    }

    static AccessDeniedException departmentAccessDenied() {
        return new AccessDeniedException("Department not found for caller");
    }

    private static void validateRequest(
            BookingRequestPolicy.Request parsed, java.time.Duration maxDuration, Instant now) {
        try {
            BookingRequestPolicy.validate(parsed, maxDuration, now);
        } catch (BookingRequestPolicy.ValidationException e) {
            throw new BookingValidationException(
                    e.code(),
                    e.getMessage(),
                    e.fields().stream()
                            .map(error ->
                                    new BookingValidationException.FieldError(
                                            error.field(), error.message()))
                            .toList());
        }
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

    private BookingRequestPolicy.Request parseAndValidateSyntax(Command cmd, Instant now) {
        List<BookingValidationException.FieldError> errors = new ArrayList<>();
        if (cmd.hubId() == null) {
            errors.add(new BookingValidationException.FieldError("hubId", "must not be null"));
        }
        if (cmd.type() == null || !typeCatalogue.vehicleTypes().contains(cmd.type())) {
            errors.add(new BookingValidationException.FieldError("type", "unknown vehicle type"));
        }
        if (cmd.idempotencyKey() != null
                && !IDEM_KEY_PATTERN.matcher(cmd.idempotencyKey()).matches()) {
            errors.add(
                    new BookingValidationException.FieldError(
                            "Idempotency-Key", "must match [A-Za-z0-9_-]{1,64}"));
        }

        BookingRequestPolicy.Request parsed = null;
        try {
            parsed = BookingRequestPolicy.parse(cmd.startRaw(), cmd.durationMinutes());
        } catch (BookingRequestPolicy.ValidationException e) {
            errors.addAll(
                    e.fields().stream()
                            .map(error ->
                                    new BookingValidationException.FieldError(
                                            error.field(), error.message()))
                            .toList());
        }
        if (parsed != null) {
            try {
                BookingRequestPolicy.validateHorizon(parsed, now);
            } catch (BookingRequestPolicy.ValidationException e) {
                errors.addAll(
                        e.fields().stream()
                                .map(error ->
                                        new BookingValidationException.FieldError(
                                                error.field(), error.message()))
                                .toList());
            }
            if (cmd.idempotencyKey() == null) {
                try {
                    BookingRequestPolicy.validateStartNotPast(parsed, now);
                } catch (BookingRequestPolicy.ValidationException e) {
                    errors.addAll(
                            e.fields().stream()
                                    .map(error ->
                                            new BookingValidationException.FieldError(
                                                    error.field(), error.message()))
                                    .toList());
                }
            }
        }

        if (!errors.isEmpty()) {
            throw new BookingValidationException("VALIDATION_FAILED", "Validation failed", errors);
        }
        return parsed;
    }

    private static String fingerprint(
            Command cmd, BookingRequestPolicy.Request parsed, String route) {
        String canonical =
                route
                        + "|"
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
