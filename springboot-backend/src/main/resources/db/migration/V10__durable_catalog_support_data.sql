CREATE TABLE legacy_assignments (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_assignments (id, records) VALUES (1, '[]'::jsonb);
ALTER TABLE legacy_assignments ENABLE ROW LEVEL SECURITY;

CREATE TABLE legacy_submissions (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_submissions (id, records) VALUES (1, '[]'::jsonb);
ALTER TABLE legacy_submissions ENABLE ROW LEVEL SECURITY;

CREATE TABLE legacy_categories (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_categories (id, records) VALUES (1, '[]'::jsonb);
ALTER TABLE legacy_categories ENABLE ROW LEVEL SECURITY;

CREATE TABLE legacy_notifications (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_notifications (id, records) VALUES (1, '[]'::jsonb);
ALTER TABLE legacy_notifications ENABLE ROW LEVEL SECURITY;

CREATE TABLE legacy_quizzes (
    id smallint PRIMARY KEY CHECK (id = 1),
    records jsonb NOT NULL CHECK (jsonb_typeof(records) = 'array')
);
INSERT INTO legacy_quizzes (id, records) VALUES (1, '[]'::jsonb);
ALTER TABLE legacy_quizzes ENABLE ROW LEVEL SECURITY;
