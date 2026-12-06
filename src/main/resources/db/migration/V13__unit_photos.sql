-- V13__unit_photos.sql
ALTER TABLE units ADD COLUMN bedrooms INTEGER;
ALTER TABLE units ADD COLUMN bathrooms INTEGER;
ALTER TABLE units ADD COLUMN description VARCHAR(1000);
ALTER TABLE units ADD CONSTRAINT chk_units_bedrooms CHECK (bedrooms IS NULL OR bedrooms BETWEEN 0 AND 20);
ALTER TABLE units ADD CONSTRAINT chk_units_bathrooms CHECK (bathrooms IS NULL OR bathrooms BETWEEN 0 AND 20);

CREATE TABLE unit_photos (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    sort_order INTEGER NOT NULL,
    width INTEGER NOT NULL,
    height INTEGER NOT NULL,
    content BYTEA NOT NULL,
    thumb BYTEA NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_unit_photos_unit ON unit_photos(unit_id, sort_order, created_at);
