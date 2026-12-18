package pt.ua.workwheels.maintenance.application;

/** {@code created} is false for the idempotent answer with the existing relocation. */
public record RelocationResult(RelocationView relocation, boolean created) {}
