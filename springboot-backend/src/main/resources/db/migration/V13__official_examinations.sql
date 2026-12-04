CREATE TABLE official_exams (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    course_id bigint NOT NULL,
    teacher_id integer NOT NULL REFERENCES users(id),
    title varchar(120) NOT NULL,
    opens_at timestamptz NOT NULL,
    closes_at timestamptz NOT NULL CHECK (closes_at > opens_at),
    duration_seconds integer NOT NULL CHECK (duration_seconds BETWEEN 1 AND 86400),
    questions jsonb NOT NULL,
    published boolean NOT NULL DEFAULT false
);
CREATE TABLE official_exam_attempts (
    exam_id bigint NOT NULL REFERENCES official_exams(id),
    student_id integer NOT NULL REFERENCES users(id),
    started_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    answers jsonb NOT NULL DEFAULT '{}'::jsonb,
    submitted_at timestamptz,
    score integer,
    PRIMARY KEY (exam_id, student_id)
);
ALTER TABLE official_exams ENABLE ROW LEVEL SECURITY;
ALTER TABLE official_exam_attempts ENABLE ROW LEVEL SECURITY;
