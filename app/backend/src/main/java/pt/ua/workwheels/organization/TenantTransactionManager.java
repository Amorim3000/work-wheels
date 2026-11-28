package pt.ua.workwheels.organization;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;

/**
 * Binds the thread's {@link TenantContext} to every transaction as transaction-local settings
 * (set_config(..., true)), which the row-level-security policies read. Transaction-local means
 * COMMIT/ROLLBACK clears them, so a pooled connection can never carry one caller's scope to the
 * next. Without a scope nothing is set and the policies match no row. Limit: only work inside a
 * Spring transaction is covered; autocommit JDBC outside one sees no tenant rows.
 */
final class TenantTransactionManager extends JpaTransactionManager {
    TenantTransactionManager(EntityManagerFactory entityManagerFactory, DataSource dataSource) {
        super(entityManagerFactory);
        setDataSource(dataSource);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        Scope scope = TenantContext.current();
        if (scope == null) {
            return;
        }
        Connection connection = DataSourceUtils.getConnection(getDataSource());
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT set_config('app.cross_organization', ?, true), set_config('app.organization_id', ?, true)")) {
            statement.setString(1, scope.allOrganizations() ? "on" : "off");
            statement.setString(
                    2, scope.organizationId() == null ? "" : scope.organizationId().toString());
            statement.execute();
        } catch (SQLException e) {
            // Failing to bind the scope must fail the transaction, never run it unscoped.
            throw new TransactionSystemException(
                    "Could not bind the tenant scope to the transaction", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, getDataSource());
        }
    }
}
