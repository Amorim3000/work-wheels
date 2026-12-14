package pt.ua.workwheels.reporting.application;

import java.time.Instant;

/** The ticket summary of the dashboard (W26-D2), fleet-wide (W26-D9), with the time of the read. */
public record TicketPanel(Instant generatedAt, long open, long unassigned, long nearDeadline) {}
