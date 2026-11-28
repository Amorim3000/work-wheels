package pt.ua.workwheels.fleet.adapter.web;

import java.util.Map;

/**
 * Everything is nullable on purpose: the domain, not JSON binding, decides what is invalid (422,
 * not 400).
 */
record VehicleRequest(
        String identifier, String type, Map<String, String> attributes, Long version) {}
