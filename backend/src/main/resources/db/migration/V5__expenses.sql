-- Everyday spending imported from receipts or shopping lists (CSV). One purchase is one file; its items are the lines.
-- Money is exact decimal text, like everywhere else. Deleting a purchase deletes its items.
CREATE TABLE expense_purchase (
    id           INTEGER PRIMARY KEY,
    purchased_on TEXT NOT NULL,
    store        TEXT,
    file_name    TEXT,
    file_sha256  TEXT,
    imported_at  TEXT NOT NULL
);

CREATE INDEX ix_expense_purchase_day ON expense_purchase (purchased_on);
CREATE INDEX ix_expense_purchase_sha ON expense_purchase (file_sha256);

CREATE TABLE expense_item (
    id          INTEGER PRIMARY KEY,
    purchase_id INTEGER NOT NULL REFERENCES expense_purchase (id) ON DELETE CASCADE,
    position    INTEGER NOT NULL,
    name        TEXT NOT NULL,
    category    TEXT NOT NULL,
    unit_price  TEXT NOT NULL,
    quantity    TEXT NOT NULL,
    total       TEXT NOT NULL
);

CREATE INDEX ix_expense_item_purchase ON expense_item (purchase_id);
