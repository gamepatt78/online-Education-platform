CREATE TABLE legacy_certificates (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_certificates (id, records) VALUES (1, '[]'::jsonb);
