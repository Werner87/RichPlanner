-- The symbol that last worked for an instrument at a price source, so the next download starts with it.
-- It is a convenience; deleting a row only means the symbol is guessed again.
CREATE TABLE instrument_symbol (
    instrument_id INTEGER PRIMARY KEY REFERENCES instrument (id) ON DELETE CASCADE,
    source        TEXT NOT NULL,
    symbol        TEXT NOT NULL,
    verified_at   TEXT NOT NULL
);