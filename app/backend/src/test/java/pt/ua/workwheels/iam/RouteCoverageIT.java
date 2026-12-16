package pt.ua.workwheels.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/**
 * WW-85 AC3, completeness: every controller and actuator route of the running application has a row
 * in {@link RouteRegistry}, and every row names a route that exists. The sign-in and sign-out
 * endpoints are filters, not handlers: SignInAndSessionIT and AccessMatrixIT cover them by name.
 */
class RouteCoverageIT extends RunningServer {
    /** Only reached by an internal error dispatch. */
    private static final String ERROR_PAGE = "/error";

    @Autowired private ApplicationContext context;

    /** "METHOD /pattern" of every handler: controllers, API description and actuator. */
    private Set<String> served() {
        Set<String> served = new TreeSet<>();
        context.getBeansOfType(RequestMappingInfoHandlerMapping.class)
                .values()
                .forEach(mapping ->
                        mapping.getHandlerMethods()
                                .keySet()
                                .forEach(info -> {
                                    Set<String> methods =
                                            info.getMethodsCondition().getMethods().stream()
                                                    .map(Enum::name)
                                                    .collect(Collectors.toSet());
                                    for (String pattern : info.getPatternValues()) {
                                        if (pattern.startsWith(ERROR_PAGE)) {
                                            continue;
                                        }
                                        if (methods.isEmpty()) {
                                            served.add("ANY " + pattern);
                                        }
                                        methods.forEach(m -> served.add(m + " " + pattern));
                                    }
                                }));
        return served;
    }

    @Test
    void everyServedRouteHasARowAndEveryRowIsServed() {
        Set<String> rows = new TreeSet<>();
        RouteRegistry.APPLICATION.forEach(r -> rows.add(r.toString()));
        RouteRegistry.OPERATIONS.forEach(r -> rows.add(r.toString()));

        Set<String> withoutRow = served();
        withoutRow.removeAll(rows);
        assertThat(withoutRow).as("served routes without a row in the matrix").isEmpty();
        rows.removeAll(served());
        assertThat(rows).as("rows that name no served route").isEmpty();
    }
}
