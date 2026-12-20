-- Instrument card: facts that XTB reports do not contain, maintained by the user.
-- ter is a fraction stored as exact decimal text (0.0020 = 0.20%).
-- image_path is a file name inside the application's instrument-images folder.

ALTER TABLE instrument ADD COLUMN distribution_policy TEXT;
ALTER TABLE instrument ADD COLUMN replication TEXT;
ALTER TABLE instrument ADD COLUMN ter TEXT;
ALTER TABLE instrument ADD COLUMN image_path TEXT;
ALTER TABLE instrument ADD COLUMN notes TEXT;
