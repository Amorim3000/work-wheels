package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import pt.ua.workwheels.organization.api.Role;

/**
 * The full actor x role matrix of the shared membership policy (XD-15d, DEC-07, WW86-D02). Oracle:
 * the table in specs/WW-22-departments/test-design/README.md, written by an independent agent
 * before this code; "A" = allowed, "-" = 403 TARGET_NOT_ALLOWED.
 */
class MembershipPolicyTest {
    private static final String ACTOR = "actor-sub";
    private static final String TARGET = "target-sub";

    //                       EMPLOYEE CLIENT_MANAGER TECHNICIAN FLEET_MANAGER ADMIN
    static Stream<Arguments> matrix() {
        return Stream.of(
                        row(Role.ADMIN, "-", "A", "-", "A", "-"),
                        row(Role.FLEET_MANAGER, "-", "A", "A", "-", "-"),
                        row(Role.CLIENT_MANAGER, "A", "-", "-", "-", "-"),
                        row(Role.EMPLOYEE, "-", "-", "-", "-", "-"),
                        row(Role.TECHNICIAN, "-", "-", "-", "-", "-"))
                .flatMap(s -> s);
    }

    private static Stream<Arguments> row(Role actor, String... cells) {
        Role[] columns = {
            Role.EMPLOYEE, Role.CLIENT_MANAGER, Role.TECHNICIAN, Role.FLEET_MANAGER, Role.ADMIN
        };
        return Stream.of(0, 1, 2, 3, 4)
                .map(i -> Arguments.of(actor, columns[i], "A".equals(cells[i])));
    }

    @ParameterizedTest(name = "{0} manages {1}: {2}")
    @MethodSource("matrix")
    void eachActorManagesExactlyTheRolesOfItsRow(Role actor, Role role, boolean allowed) {
        assertThat(MembershipPolicy.mayManage(EnumSet.of(actor), role)).isEqualTo(allowed);
        // Setting or removing the role of another person follows the same cell.
        assertThat(MembershipPolicy.mayChange(Set.of(actor), ACTOR, TARGET, Set.of(role)))
                .isEqualTo(allowed);
    }

    @Test
    void severalRolesGiveTheUnionOfTheirRowsAndNoRoleImpliesAnother() {
        Set<Role> fleetAndAdmin = EnumSet.of(Role.FLEET_MANAGER, Role.ADMIN);
        assertThat(MembershipPolicy.manageableBy(fleetAndAdmin))
                .containsExactlyInAnyOrder(
                        Role.CLIENT_MANAGER, Role.TECHNICIAN, Role.FLEET_MANAGER);
        assertThat(MembershipPolicy.manageableBy(EnumSet.of(Role.CLIENT_MANAGER, Role.EMPLOYEE)))
                .containsExactly(Role.EMPLOYEE);
        assertThat(MembershipPolicy.manageableBy(EnumSet.noneOf(Role.class))).isEmpty();
    }

    @Test
    void nobodyChangesHisOwnRolesNotEvenAnAllowedOne() {
        assertThat(
                        MembershipPolicy.mayChange(
                                Set.of(Role.CLIENT_MANAGER), ACTOR, ACTOR, Set.of(Role.EMPLOYEE)))
                .isFalse();
        assertThat(MembershipPolicy.mayChange(Set.of(Role.ADMIN), ACTOR, ACTOR, Set.of()))
                .isFalse();
    }

    @Test
    void aChangeIsRefusedWhenAnyOfItsRolesIsOutsideTheActorsRow() {
        assertThat(
                        MembershipPolicy.mayChange(
                                Set.of(Role.CLIENT_MANAGER),
                                ACTOR,
                                TARGET,
                                Set.of(Role.EMPLOYEE, Role.CLIENT_MANAGER)))
                .isFalse();
        assertThat(MembershipPolicy.mayChange(Set.of(Role.CLIENT_MANAGER), ACTOR, TARGET, Set.of()))
                .as("a change that touches no role (a department move) is the actor's to make")
                .isTrue();
    }

    @Test
    void theResultingRolesKeepWhatTheActorMayNotManage() {
        // DEC-07: the request states the target set within the actor's authority; every other role
        // the person holds stays as it is.
        assertThat(
                        MembershipPolicy.resultingRoles(
                                Set.of(Role.CLIENT_MANAGER),
                                EnumSet.of(Role.CLIENT_MANAGER, Role.EMPLOYEE),
                                Set.of()))
                .containsExactly(Role.CLIENT_MANAGER);
        assertThat(
                        MembershipPolicy.resultingRoles(
                                Set.of(Role.CLIENT_MANAGER),
                                EnumSet.of(Role.TECHNICIAN),
                                Set.of(Role.EMPLOYEE)))
                .containsExactlyInAnyOrder(Role.TECHNICIAN, Role.EMPLOYEE);
    }
}
