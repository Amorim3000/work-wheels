package pt.ua.workwheels.api;

public record StatusResponse(String service, String status, String release) {
    public StatusResponse(String service, String status) {
        this(service, status, "dev");
    }
}
