CREATE TABLE assignment_work (
    assignment_id bigint NOT NULL,
    student_id integer NOT NULL REFERENCES users(id),
    submission_text text NOT NULL CHECK (length(submission_text) BETWEEN 1 AND 20000),
    submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    grade integer CHECK (grade >= 0),
    feedback text,
    graded_at timestamptz,
    PRIMARY KEY (assignment_id, student_id)
);
ALTER TABLE assignment_work ENABLE ROW LEVEL SECURITY;
