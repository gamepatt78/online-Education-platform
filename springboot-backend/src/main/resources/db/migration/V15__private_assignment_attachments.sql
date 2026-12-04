CREATE TABLE assignment_attachments (
    assignment_id bigint NOT NULL,
    student_id integer NOT NULL,
    object_key uuid NOT NULL UNIQUE,
    media_type varchar(32) NOT NULL,
    size_bytes integer NOT NULL CHECK (size_bytes BETWEEN 1 AND 5242880),
    PRIMARY KEY (assignment_id, student_id),
    FOREIGN KEY (assignment_id, student_id) REFERENCES assignment_work(assignment_id, student_id)
);
ALTER TABLE assignment_attachments ENABLE ROW LEVEL SECURITY;
