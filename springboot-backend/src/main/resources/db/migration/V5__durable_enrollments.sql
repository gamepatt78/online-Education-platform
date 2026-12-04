CREATE TABLE legacy_enrollments (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_enrollments (id, records) VALUES (1, '[]'::jsonb);
