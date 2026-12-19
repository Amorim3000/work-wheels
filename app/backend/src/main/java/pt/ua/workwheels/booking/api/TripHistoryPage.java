package pt.ua.workwheels.booking.api;

import java.util.List;

public record TripHistoryPage(List<TripFacts> items, boolean hasMore) {
    public TripHistoryPage {
        items = List.copyOf(items);
    }
}
