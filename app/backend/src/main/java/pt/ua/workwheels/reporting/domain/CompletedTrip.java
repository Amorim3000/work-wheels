package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A trip that ended as Completed, with its actual times and the department stored on its booking at
 * acceptance (BR19), never the employee's current one.
 */
public record CompletedTrip(UUID departmentId, Instant actualStart, Instant actualEnd) {}
