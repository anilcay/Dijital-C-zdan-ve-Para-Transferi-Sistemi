package com.anilcay.wallet.wallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "wallets")
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "wallet_number", nullable = false, updatable = false, length = 12)
    private String walletNumber;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Required by JPA. */
    protected Wallet() {
    }

    public Wallet(Long userId, String walletNumber, Instant createdAt) {
        this.userId = userId;
        this.walletNumber = walletNumber;
        this.balance = new BigDecimal("0.00");
        this.createdAt = createdAt;
    }

    /** Only call this on a wallet read with {@link WalletRepository#lockById}. */
    public void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }

    /** Same rule as {@link #credit}. The caller has already checked the balance; this is the last defence. */
    public void debit(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) {
            throw new IllegalStateException("Debit would make the balance negative, wallet id " + id);
        }
        balance = balance.subtract(amount);
    }

    public Long getId() {
        return id;
    }

    public String getWalletNumber() {
        return walletNumber;
    }

    public BigDecimal getBalance() {
        return balance;
    }
}
