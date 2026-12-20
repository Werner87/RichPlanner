-- Conventions: money = exact decimal text, timestamps = ISO-8601 UTC text, dates = ISO-8601 text.
-- Enumerated columns (type, kind, ...) are validated in Java, not with CHECK, so they can grow
-- without rebuilding tables.

CREATE TABLE account (
    id         INTEGER PRIMARY KEY,
    xtb_number TEXT NOT NULL UNIQUE,
    name       TEXT NOT NULL,
    type       TEXT NOT NULL CHECK (type IN ('STANDARD', 'IKE'))
);

-- A product is a sub-account inside an account, e.g. "My Trades", "Investment Plans", "IKE".
-- default_currency is the quote currency assumed for instruments traded in it.
CREATE TABLE product (
    id               INTEGER PRIMARY KEY,
    account_id       INTEGER NOT NULL REFERENCES account (id),
    name             TEXT NOT NULL,
    default_currency TEXT NOT NULL,
    UNIQUE (account_id, name)
);

CREATE TABLE instrument (
    id       INTEGER PRIMARY KEY,
    ticker   TEXT NOT NULL UNIQUE,
    name     TEXT NOT NULL,
    category TEXT,
    isin     TEXT,
    currency TEXT
);

CREATE TABLE import_batch (
    id          INTEGER PRIMARY KEY,
    account_id  INTEGER NOT NULL REFERENCES account (id),
    file_name   TEXT NOT NULL,
    file_sha256 TEXT NOT NULL,
    report_type TEXT NOT NULL,
    as_of       TEXT NOT NULL,
    imported_at TEXT NOT NULL,
    status      TEXT NOT NULL CHECK (status IN ('COMPLETED', 'FAILED')),
    message     TEXT
);

-- The same file can be imported once; a failed attempt may be retried.
CREATE UNIQUE INDEX ux_import_batch_completed_sha
    ON import_batch (file_sha256) WHERE status = 'COMPLETED';

CREATE TABLE cash_operation (
    id            INTEGER PRIMARY KEY,
    account_id    INTEGER NOT NULL REFERENCES account (id),
    product_id    INTEGER NOT NULL REFERENCES product (id),
    xtb_op_id     TEXT NOT NULL,
    xtb_type      TEXT NOT NULL,
    kind          TEXT NOT NULL,
    occurred_at   TEXT NOT NULL,
    amount        TEXT NOT NULL,
    instrument_id INTEGER REFERENCES instrument (id),
    position_ref  TEXT,
    comment       TEXT,
    batch_id      INTEGER NOT NULL REFERENCES import_batch (id),
    UNIQUE (account_id, xtb_op_id)
);

CREATE INDEX ix_cash_operation_time ON cash_operation (occurred_at);
CREATE INDEX ix_cash_operation_kind ON cash_operation (account_id, kind);

CREATE TABLE position_lot (
    id              INTEGER PRIMARY KEY,
    account_id      INTEGER NOT NULL REFERENCES account (id),
    product_id      INTEGER NOT NULL REFERENCES product (id),
    xtb_position_id TEXT NOT NULL,
    instrument_id   INTEGER NOT NULL REFERENCES instrument (id),
    opened_at       TEXT NOT NULL,
    volume          TEXT NOT NULL,
    open_price      TEXT NOT NULL,
    closed_volume   TEXT NOT NULL DEFAULT '0',
    first_batch_id  INTEGER NOT NULL REFERENCES import_batch (id),
    UNIQUE (account_id, xtb_position_id)
);

-- Valuation of a lot as of an import. Only real report data, never reconstructed prices.
CREATE TABLE position_snapshot (
    id            INTEGER PRIMARY KEY,
    batch_id      INTEGER NOT NULL REFERENCES import_batch (id),
    lot_id        INTEGER NOT NULL REFERENCES position_lot (id),
    as_of         TEXT NOT NULL,
    volume        TEXT NOT NULL,
    value_pln     TEXT NOT NULL,
    current_price TEXT,
    implied_fx    TEXT,
    net_profit    TEXT,
    UNIQUE (batch_id, lot_id)
);

CREATE TABLE cash_snapshot (
    batch_id   INTEGER NOT NULL REFERENCES import_batch (id),
    account_id INTEGER NOT NULL REFERENCES account (id),
    as_of      TEXT NOT NULL,
    balance    TEXT NOT NULL,
    PRIMARY KEY (batch_id, account_id)
);

-- source: REPORT, IMPLIED or MANUAL.
CREATE TABLE fx_rate (
    id        INTEGER PRIMARY KEY,
    pair      TEXT NOT NULL,
    rate_date TEXT NOT NULL,
    rate      TEXT NOT NULL,
    source    TEXT NOT NULL,
    UNIQUE (pair, rate_date, source)
);

-- Scenarios never reference or modify real portfolio rows; start_batch_id only points at the
-- import whose portfolio state is used as the starting point.
CREATE TABLE scenario (
    id             INTEGER PRIMARY KEY,
    name           TEXT NOT NULL,
    description    TEXT NOT NULL DEFAULT '',
    start_mode     TEXT NOT NULL,
    start_date     TEXT NOT NULL,
    start_batch_id INTEGER REFERENCES import_batch (id),
    params_json    TEXT NOT NULL,
    created_at     TEXT NOT NULL,
    updated_at     TEXT NOT NULL
);

CREATE TABLE app_setting (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
