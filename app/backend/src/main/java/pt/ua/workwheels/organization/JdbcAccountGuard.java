package pt.ua.workwheels.organization;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.AccountDeactivatedException;
import pt.ua.workwheels.organization.api.AccountGuard;

@Service
class JdbcAccountGuard implements AccountGuard {
    private final JdbcClient jdbc;

    JdbcAccountGuard(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireActiveShared(String subject) {
        String status =
                jdbc.sql("SELECT status FROM account WHERE subject = ? FOR SHARE")
                        .param(subject)
                        .query(String.class)
                        .optional()
                        .orElseThrow(
                                () -> new AccountDeactivatedException("Account is not active"));
        if (!"ACTIVE".equals(status)) {
            throw new AccountDeactivatedException("Account is deactivated");
        }
    }
}
