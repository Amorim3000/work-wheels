package pt.ua.workwheels.maintenance.api;

/**
 * Counts of unresolved tickets (decision W26-D2): {@code open} every unresolved ticket, {@code
 * unassigned} those still waiting for a technician, {@code nearDeadline} every unresolved ticket,
 * assigned or not, within the WW-116 D1 time threshold (W26-D1, decided by the Product Owner on
 * 2026-12-10 in PR #107).
 */
public record TicketSummary(long open, long unassigned, long nearDeadline) {}
