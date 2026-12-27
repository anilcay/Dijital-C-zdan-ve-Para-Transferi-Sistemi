package com.anilcay.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anilcay.wallet.support.IntegrationTest;
import com.anilcay.wallet.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class DatabaseConstraintTest extends IntegrationTest {

    /** Even if the service had a bug, the database itself refuses a negative balance. */
    @Test
    void databaseRefusesNegativeBalance() {
        TestUser ayse = newUserWithBalance("ayse", "50.00");

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE wallets SET balance = -0.01 WHERE wallet_number = ?", ayse.walletNumber()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_wallets_balance");

        assertThat(balanceOf(ayse)).isEqualByComparingTo("50.00");
    }
}
