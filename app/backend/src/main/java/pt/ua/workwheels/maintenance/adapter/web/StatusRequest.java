package pt.ua.workwheels.maintenance.adapter.web;

/** WW-35: the target status ({@code IN_PROGRESS} or {@code RESOLVED}) and the version last seen. */
record StatusRequest(String status, Long version) {}
