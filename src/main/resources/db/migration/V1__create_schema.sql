CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE wallets (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT        NOT NULL REFERENCES users (id),
    wallet_number VARCHAR(12)   NOT NULL,
    balance       NUMERIC(19,2) NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_wallets_user UNIQUE (user_id),
    CONSTRAINT uq_wallets_number UNIQUE (wallet_number),
    CONSTRAINT ck_wallets_number CHECK (wallet_number ~ '^[1-9][0-9]{11}$'),
    CONSTRAINT ck_wallets_balance CHECK (balance >= 0)
);

CREATE TABLE transfers (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_wallet_id   BIGINT        NOT NULL REFERENCES wallets (id),
    receiver_wallet_id BIGINT        NOT NULL REFERENCES wallets (id),
    amount             NUMERIC(19,2) NOT NULL,
    created_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_transfers_amount CHECK (amount > 0),
    CONSTRAINT ck_transfers_not_self CHECK (sender_wallet_id <> receiver_wallet_id)
);

CREATE TABLE ledger_entries (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    wallet_id     BIGINT        NOT NULL REFERENCES wallets (id),
    transfer_id   BIGINT        REFERENCES transfers (id),
    type          VARCHAR(20)   NOT NULL,
    amount        NUMERIC(19,2) NOT NULL,
    balance_after NUMERIC(19,2) NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_ledger_transfer_type UNIQUE (transfer_id, type),
    CONSTRAINT ck_ledger_balance_after CHECK (balance_after >= 0),
    CONSTRAINT ck_ledger_type CHECK (
        (type = 'DEPOSIT'      AND amount > 0 AND transfer_id IS NULL) OR
        (type = 'TRANSFER_IN'  AND amount > 0 AND transfer_id IS NOT NULL) OR
        (type = 'TRANSFER_OUT' AND amount < 0 AND transfer_id IS NOT NULL)
    )
);

CREATE INDEX ix_ledger_wallet_created ON ledger_entries (wallet_id, created_at DESC, id DESC);

CREATE TABLE idempotency_keys (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users (id),
    idempotency_key VARCHAR(64)  NOT NULL,
    request_summary VARCHAR(100) NOT NULL,
    ledger_entry_id BIGINT       REFERENCES ledger_entries (id),
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_idempotency_user_key UNIQUE (user_id, idempotency_key)
);
