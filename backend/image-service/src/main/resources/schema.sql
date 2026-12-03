CREATE TABLE IF NOT EXISTS generated_images (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    prompt VARCHAR(4000) NOT NULL,
    png BYTEA NOT NULL CHECK (octet_length(png) BETWEEN 8 AND 2097152),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS generated_images_owner_created_idx
    ON generated_images(owner_id, created_at DESC, id DESC);

-- Durable job metadata. Existing gallery rows are preserved.
CREATE TABLE IF NOT EXISTS image_jobs (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    prompt VARCHAR(4000) NOT NULL CHECK (length(btrim(prompt)) > 0),
    status VARCHAR(16) NOT NULL DEFAULT 'queued'
        CHECK (status IN ('queued','generating','completed','failed','cancelled')),
    stage VARCHAR(64) NOT NULL DEFAULT 'queued',
    completed_steps INTEGER,
    total_steps INTEGER,
    native_job_id VARCHAR(128),
    image_id UUID REFERENCES generated_images(id) ON DELETE SET NULL,
    error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((completed_steps IS NULL AND total_steps IS NULL) OR
        (completed_steps IS NOT NULL AND total_steps IS NOT NULL
         AND total_steps > 0 AND completed_steps BETWEEN 0 AND total_steps))
);
CREATE INDEX IF NOT EXISTS image_jobs_owner_created_idx
    ON image_jobs(owner_id, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS image_jobs_active_idx
    ON image_jobs(created_at) WHERE status IN ('queued','generating');

-- One outbox event per submitted job; broker publication is a separate phase.
CREATE TABLE IF NOT EXISTS image_job_outbox (
    job_id UUID PRIMARY KEY REFERENCES image_jobs(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS image_job_outbox_pending_idx
    ON image_job_outbox(next_attempt_at, created_at) WHERE published_at IS NULL;

-- Each retry is a new job, keeping original dead-letter messages harmless.
ALTER TABLE image_jobs ADD COLUMN IF NOT EXISTS retry_of UUID REFERENCES image_jobs(id);
ALTER TABLE image_jobs ADD COLUMN IF NOT EXISTS retry_depth INTEGER NOT NULL DEFAULT 0 CHECK (retry_depth BETWEEN 0 AND 3);
CREATE UNIQUE INDEX IF NOT EXISTS image_jobs_retry_of_unique ON image_jobs(retry_of) WHERE retry_of IS NOT NULL;
