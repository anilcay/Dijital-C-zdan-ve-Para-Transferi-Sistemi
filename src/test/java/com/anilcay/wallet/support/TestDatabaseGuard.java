package com.anilcay.wallet.support;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;

/** Stops the tests before they migrate or clean a database that is not meant for testing. */
public final class TestDatabaseGuard {

    private TestDatabaseGuard() {
    }

    public static void check(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            checkName(connection.getCatalog());
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the test database name", e);
        }
    }

    public static void checkName(String databaseName) {
        if (databaseName == null || !databaseName.endsWith("_test")) {
            throw new IllegalStateException(
                    "Tests only run on a database whose name ends with _test, but got: " + databaseName);
        }
    }
}
