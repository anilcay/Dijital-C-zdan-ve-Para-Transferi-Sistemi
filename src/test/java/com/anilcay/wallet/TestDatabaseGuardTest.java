package com.anilcay.wallet;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anilcay.wallet.support.TestDatabaseGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TestDatabaseGuardTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"wallet", "postgres", "wallet_test_backup", "test"})
    void rejectsOtherDatabases(String name) {
        assertThatThrownBy(() -> TestDatabaseGuard.checkName(name)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void acceptsTestDatabase() {
        assertThatCode(() -> TestDatabaseGuard.checkName("wallet_test")).doesNotThrowAnyException();
    }
}
