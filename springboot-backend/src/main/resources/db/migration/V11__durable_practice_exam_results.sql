CREATE TABLE legacy_exam_results (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_exam_results (id, records) VALUES (1, '[]'::jsonb);
ALTER TABLE legacy_exam_results ENABLE ROW LEVEL SECURITY;
