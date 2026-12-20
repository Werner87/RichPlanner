-- Historical prices, downloaded on request or imported from a file. They are reference data only:
-- nothing here is part of the real portfolio, and deleting a series never touches real data.
CREATE TABLE price_series (
    id             INTEGER PRIMARY KEY,
    kind           TEXT NOT NULL CHECK (kind IN ('PRICE', 'FX')),
    instrument_id  INTEGER REFERENCES instrument (id) ON DELETE CASCADE,
    -- PRICE: currency the prices are quoted in. FX: the currency being priced (1 unit of it ...)
    currency       TEXT NOT NULL,
    -- FX only: the currency the rate is expressed in (... costs this many units), always PLN here.
    quote_currency TEXT,
    source         TEXT NOT NULL CHECK (source IN ('YAHOO', 'CSV')),
    symbol         TEXT NOT NULL,
    fetched_at     TEXT NOT NULL,
    CHECK ((kind = 'PRICE' AND instrument_id IS NOT NULL AND quote_currency IS NULL)
        OR (kind = 'FX' AND instrument_id IS NULL AND quote_currency IS NOT NULL))
);

CREATE UNIQUE INDEX price_series_instrument ON price_series (instrument_id) WHERE kind = 'PRICE';
CREATE UNIQUE INDEX price_series_fx ON price_series (currency, quote_currency) WHERE kind = 'FX';

CREATE TABLE price_point (
    series_id INTEGER NOT NULL REFERENCES price_series (id) ON DELETE CASCADE,
    day       TEXT NOT NULL,
    close     TEXT NOT NULL,
    -- Close adjusted for dividends and splits (total return); equals close when the source has none.
    adj_close TEXT NOT NULL,
    PRIMARY KEY (series_id, day)
) WITHOUT ROWID;