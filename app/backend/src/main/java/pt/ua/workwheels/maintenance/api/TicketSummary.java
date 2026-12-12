package pt.ua.workwheels.maintenance.api;

/**
 * Counts of unresolved tickets (decision W26-D2): {@code open} every unresolved ticket, {@code
 * unassigned} those still waiting for a technician, {@code nearDeadline} the ones the operator list
 * highlights (WW-116 D1, W26-D1).
 */
public record TicketSummary(long open, long unassigned, long nearDeadline) {}
