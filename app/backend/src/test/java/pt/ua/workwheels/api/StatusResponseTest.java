package pt.ua.workwheels.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class StatusResponseTest {
    @Test
    void statusResponsePreservesContract() {
        var response = new StatusResponse("work-wheels", "skeleton");
        assertEquals("work-wheels", response.service());
        assertEquals("skeleton", response.status());
    }
}
