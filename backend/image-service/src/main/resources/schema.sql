CREATE TABLE IF NOT EXISTS generated_images (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    prompt VARCHAR(4000) NOT NULL,
    png BYTEA NOT NULL CHECK (octet_length(png) BETWEEN 8 AND 2097152),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS generated_images_owner_created_idx
    ON generated_images(owner_id, created_at DESC, id DESC);
