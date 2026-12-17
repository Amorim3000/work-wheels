package pt.ua.workwheels.fleet.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.VehicleTicketGuard;
import pt.ua.workwheels.fleet.domain.AllocationRefusedException;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.organization.api.HubCapacity;

/**
 * WW-13: allocates a number of pool vehicles to a client organization, all or none, in one
 * transaction under the caller's operator scope.
 *
 * <p>Lock order (XD-17): the organization row (taken by the BR23 check), then the vehicles'
 * maintenance locks in {@link VehicleTicketGuard#inLockOrder lock order}, then their rows. Only as
 * many vehicles as are still missing are locked at each step, so the rest of the pool stays free
 * for ticket writes, and vehicles already ticketed are not locked at all.
 *
 * <p>The pool is the one read when the operation starts: a vehicle that enters it later (including
 * one whose ticket is resolved meanwhile) is not taken and not counted as available; a new request
 * finds it. Because every allocation walks the pool in the same lock order, taking more after
 * finding some ineligible cannot deadlock with another allocation. No {@code SKIP LOCKED}: a
 * vehicle that is busy is waited for, never counted as missing.
 */
@Service
@Transactional
public class VehicleAllocationService {
    /** What an accepted allocation did; {@code decision} carries F before it and C. */
    public record Allocation(List<UUID> vehicleIds, CapacityDecision decision) {
        public int allocatedVehiclesTotal() {
            return decision.allocatedVehicles() + vehicleIds.size();
        }
    }

    private final VehicleService vehicleService;
    private final VehicleRepository vehicles;
    private final VehicleTicketGuard tickets;
    private final HubCapacity capacity;
    private final ClientDirectory clients;

    VehicleAllocationService(
            VehicleService vehicleService,
            VehicleRepository vehicles,
            VehicleTicketGuard tickets,
            HubCapacity capacity,
            ClientDirectory clients) {
        this.vehicleService = vehicleService;
        this.vehicles = vehicles;
        this.tickets = tickets;
        this.capacity = capacity;
        this.clients = clients;
    }

    /**
     * @param expectedAllocatedCount optional: the F the caller saw, to refuse a repeated or stale
     *     submission. It is not an idempotency key.
     * @throws AllocationRefusedException with nothing changed
     */
    public Allocation allocate(
            UUID organizationId, int count, Integer expectedAllocatedCount, String actorSubject) {
        if (clients.clients().stream().noneMatch(c -> c.id().equals(organizationId))) {
            throw new AllocationRefusedException.UnknownOrganization();
        }
        // Before any vehicle lock; also serializes changes of this organization's F and C.
        CapacityDecision decision = capacity.admitAllocation(organizationId, count);
        if (decision.outcome() == CapacityDecision.Outcome.HUB_NOT_FOUND) {
            throw new AllocationRefusedException.UnknownOrganization();
        }
        if (!decision.accepted()) {
            throw new AllocationRefusedException.BeyondCapacity(
                    decision.sumEffectiveCapacity(), decision.allocatedVehicles(), count);
        }
        if (expectedAllocatedCount != null
                && expectedAllocatedCount != decision.allocatedVehicles()) {
            throw new AllocationRefusedException.CountChanged(decision.allocatedVehicles());
        }
        List<Vehicle> picked = pickAndLock(count);
        picked.forEach(v -> vehicleService.allocate(v, organizationId, actorSubject));
        return new Allocation(picked.stream().map(Vehicle::id).toList(), decision);
    }

    /**
     * How many pool vehicles an allocation started now could take. Informative: nothing is locked,
     * so the allocation itself decides again.
     */
    @Transactional(readOnly = true)
    public int availableInPool() {
        return eligibleNow().size();
    }

    /** The pool without the vehicles that have an unresolved ticket, read without locks. */
    private List<UUID> eligibleNow() {
        List<UUID> pool = vehicles.idsEligibleForAllocation();
        Set<UUID> ticketed = tickets.findWithUnresolvedTickets(pool);
        return pool.stream().filter(id -> !ticketed.contains(id)).toList();
    }

    /** Exactly {@code count} eligible vehicles, locked; or the refusal that says how many are. */
    private List<Vehicle> pickAndLock(int count) {
        // Ticketed vehicles are left out before locking: every lock holds a slot of PostgreSQL's
        // shared lock table until commit, and a pool can hold many vehicles waiting for repair.
        List<UUID> candidates = tickets.inLockOrder(eligibleNow());
        List<Vehicle> picked = new ArrayList<>();
        int next = 0;
        while (picked.size() < count && next < candidates.size()) {
            List<UUID> chunk =
                    candidates.subList(
                            next, Math.min(candidates.size(), next + count - picked.size()));
            next += chunk.size();
            Set<UUID> ticketed = tickets.lockAndFindWithUnresolvedTickets(chunk);
            for (UUID id : chunk) {
                if (!ticketed.contains(id)) {
                    // Read again under the row lock: it may have left the pool while we waited.
                    vehicles.findByIdForUpdate(id)
                            .filter(Vehicle::eligibleForAllocation)
                            .ifPresent(picked::add);
                }
            }
        }
        if (picked.size() < count) {
            // Every candidate was locked and checked. A vehicle that joined the pool after the
            // candidates were read is not counted: taking its lock now could break the lock order.
            // "available" is therefore the count at that reading, not a later snapshot.
            throw new AllocationRefusedException.NotEnoughVehicles(picked.size());
        }
        return picked;
    }
}
