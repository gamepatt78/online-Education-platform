CREATE TABLE monitoring_images (
    log_id integer PRIMARY KEY REFERENCES exam_logs(id) ON DELETE CASCADE,
    image_bytes bytea NOT NULL CHECK (octet_length(image_bytes) BETWEEN 1 AND 1000000)
);
ALTER TABLE monitoring_images ENABLE ROW LEVEL SECURITY;
CREATE INDEX exam_logs_image_reference_idx ON exam_logs (image_url) WHERE image_url <> '';
