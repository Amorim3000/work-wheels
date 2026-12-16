package pt.ua.workwheels.organization.adapter.web;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.AccountAdministration;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;

/**
 * How a Fleet Manager chooses the account whose roles to change (WW-86). The route gate lets only
 * FLEET_MANAGER in; the administrator has the full list instead. A search text is required, so this
 * is not a way to browse the platform's accounts.
 */
@RestController
@RequestMapping("/api/v1/role-targets")
class RoleTargetController {
    static final int MIN_QUERY = 3;

    private final AccountAdministration accounts;

    RoleTargetController(AccountAdministration accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    AccountAdministration.Page search(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication auth) {
        if (query == null || query.strip().length() < MIN_QUERY || query.length() > 200) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED, "query needs 3 to 200 characters", "query");
        }
        if (page < 0 || size < 1 || size > 100) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED, "page must be at least 0 and size 1 to 100", "page");
        }
        return accounts.roleTargets(Identity.subject(auth), query, page, size);
    }
}
