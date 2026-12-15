package pt.ua.workwheels.reporting.domain;

import java.util.UUID;

/** A client organization as the dashboard lists it. */
public record Client(UUID id, String name) {}
