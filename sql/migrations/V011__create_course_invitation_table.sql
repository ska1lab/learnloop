-- M2.1 V011: Course invitation table and constraints (Issue #74).
-- Aligned with docs/subsystems/course-database.md.
-- All TIMESTAMP columns store UTC semantics without time zone; defaults explicitly convert via AT TIME ZONE 'UTC'.
-- Does NOT create M2.2-M2.4 / AI / material tables.

CREATE TABLE course_invitation (
    course_id     BIGINT      PRIMARY KEY,
    code_verifier VARCHAR(64),
    code_hint     VARCHAR(16),
    state         VARCHAR(16) NOT NULL,
    expires_at    TIMESTAMP,
    issued_by     BIGINT,
    issued_at     TIMESTAMP,
    version       INTEGER     NOT NULL DEFAULT 1,
    update_time   TIMESTAMP   NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC'),
    CONSTRAINT fk_course_invitation_course FOREIGN KEY (course_id) REFERENCES course (id) ON DELETE RESTRICT,
    CONSTRAINT fk_course_invitation_issuer FOREIGN KEY (issued_by) REFERENCES sys_user (id) ON DELETE RESTRICT,
    CONSTRAINT chk_course_invitation_state CHECK (state IN ('OPEN', 'CLOSED')),
    CONSTRAINT chk_course_invitation_version CHECK (version >= 1),
    CONSTRAINT chk_course_invitation_state_fields CHECK (
        (state = 'OPEN'
            AND code_verifier IS NOT NULL AND btrim(code_verifier) <> ''
            AND code_hint IS NOT NULL AND btrim(code_hint) <> ''
            AND expires_at IS NOT NULL
            AND issued_by IS NOT NULL
            AND issued_at IS NOT NULL)
        OR
        (state = 'CLOSED'
            AND code_verifier IS NULL
            AND code_hint IS NULL
            AND expires_at IS NULL)
    )
);

-- Globally unique verifier while OPEN, supporting direct lookup by code and collision regeneration.
CREATE UNIQUE INDEX uk_course_invitation_verifier_open
    ON course_invitation (code_verifier)
    WHERE state = 'OPEN' AND code_verifier IS NOT NULL;
