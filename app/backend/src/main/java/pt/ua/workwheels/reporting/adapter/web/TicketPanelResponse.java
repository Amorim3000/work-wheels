package pt.ua.workwheels.reporting.adapter.web;

import java.time.Instant;
import pt.ua.workwheels.reporting.application.TicketPanel;

record TicketPanelResponse(Instant generatedAt, long open, long unassigned, long nearDeadline) {
    static TicketPanelResponse of(TicketPanel panel) {
        return new TicketPanelResponse(
                panel.generatedAt(), panel.open(), panel.unassigned(), panel.nearDeadline());
    }
}
