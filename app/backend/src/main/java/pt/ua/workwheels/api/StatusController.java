package pt.ua.workwheels.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class StatusController {
    private final String release;

    public StatusController(@Value("${management.metrics.tags.release:dev}") String release) {
        this.release = release;
    }

    @GetMapping("/status")
    public StatusResponse status() {
        return new StatusResponse("work-wheels", "skeleton", release);
    }
}
