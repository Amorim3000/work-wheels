package pt.ua.workwheels.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StatusResponseTest {
    @Test
    void statusResponsePreservesContract() {
        var response = new StatusResponse("work-wheels", "skeleton");
        assertEquals("work-wheels", response.service());
        assertEquals("skeleton", response.status());
        assertEquals("dev", response.release());
    }

    @Test
    void statusControllerExposesConfiguredRelease() {
        var controller = new StatusController("0123456789ab");
        var response = controller.status();
        assertEquals("work-wheels", response.service());
        assertEquals("skeleton", response.status());
        assertEquals("0123456789ab", response.release());
    }
}
