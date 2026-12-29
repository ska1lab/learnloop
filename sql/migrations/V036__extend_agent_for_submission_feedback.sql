-- M4 MVP-02 V036: Extend agent run and unified draft for single-submission
-- feedback drafts (Issue #115). Does not alter V001-V035.

ALTER TABLE agent_run
    ALTER COLUMN point_id DROP NOT NULL;

ALTER TABLE agent_run
    DROP CONSTRAINT chk_agent_run_scene;

ALTER TABLE agent_run
    ADD CONSTRAINT chk_agent_run_scene
        CHECK (scene IN ('TASK_GENERATION', 'SUBMISSION_FEEDBACK'));

ALTER TABLE agent_run
    ADD CONSTRAINT chk_agent_run_scene_point CHECK (
        (scene = 'TASK_GENERATION' AND point_id IS NOT NULL)
        OR (scene = 'SUBMISSION_FEEDBACK' AND point_id IS NULL)
    );

ALTER TABLE agent_draft
    ALTER COLUMN point_id DROP NOT NULL,
    ALTER COLUMN point_version DROP NOT NULL,
    ALTER COLUMN input_requirement DROP NOT NULL,
    ALTER COLUMN original_title DROP NOT NULL,
    ALTER COLUMN original_instructions DROP NOT NULL;

ALTER TABLE agent_draft
    ADD COLUMN target_task_id BIGINT,
    ADD COLUMN target_task_version INTEGER,
    ADD COLUMN student_id BIGINT,
    ADD COLUMN submission_id BIGINT,
    ADD COLUMN original_feedback VARCHAR(5000),
    ADD COLUMN final_feedback VARCHAR(5000),
    ADD COLUMN evaluation_id BIGINT;

ALTER TABLE agent_draft
    DROP CONSTRAINT chk_agent_draft_scene,
    DROP CONSTRAINT chk_agent_draft_original,
    DROP CONSTRAINT chk_agent_draft_requirement,
    DROP CONSTRAINT chk_agent_draft_version,
    DROP CONSTRAINT chk_agent_draft_terminal;

ALTER TABLE agent_draft
    ADD CONSTRAINT chk_agent_draft_scene
        CHECK (scene IN ('TASK_GENERATION', 'SUBMISSION_FEEDBACK'));

ALTER TABLE agent_draft
    ADD CONSTRAINT chk_agent_draft_version
        CHECK (version >= 1 AND (point_version IS NULL OR point_version >= 1));

ALTER TABLE agent_draft
    ADD CONSTRAINT chk_agent_draft_scene_shape CHECK (
        (scene = 'TASK_GENERATION'
            AND point_id IS NOT NULL AND point_version IS NOT NULL
            AND input_requirement IS NOT NULL AND btrim(input_requirement) <> ''
            AND original_title IS NOT NULL AND btrim(original_title) <> ''
            AND original_instructions IS NOT NULL AND btrim(original_instructions) <> ''
            AND target_task_id IS NULL AND target_task_version IS NULL
            AND student_id IS NULL AND submission_id IS NULL
            AND original_feedback IS NULL AND final_feedback IS NULL
            AND evaluation_id IS NULL)
        OR (scene = 'SUBMISSION_FEEDBACK'
            AND point_id IS NULL AND point_version IS NULL
            AND input_requirement IS NULL AND original_title IS NULL AND original_instructions IS NULL
            AND target_task_id IS NOT NULL AND target_task_version IS NOT NULL AND target_task_version >= 1
            AND student_id IS NOT NULL AND submission_id IS NOT NULL
            AND original_feedback IS NOT NULL AND btrim(original_feedback) <> ''
            AND task_id IS NULL AND final_title IS NULL AND final_instructions IS NULL)
    );

ALTER TABLE agent_draft
    ADD CONSTRAINT chk_agent_draft_terminal CHECK (
        (status = 'PENDING' AND decided_at IS NULL AND decided_by IS NULL AND invalidated_reason IS NULL
            AND task_id IS NULL AND evaluation_id IS NULL
            AND final_title IS NULL AND final_instructions IS NULL AND final_feedback IS NULL)
        OR (scene = 'TASK_GENERATION' AND status = 'ACCEPTED'
            AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND invalidated_reason IS NULL
            AND task_id IS NOT NULL AND evaluation_id IS NULL AND final_feedback IS NULL
            AND final_title IS NOT NULL AND btrim(final_title) <> ''
            AND final_instructions IS NOT NULL AND btrim(final_instructions) <> '')
        OR (scene = 'TASK_GENERATION' AND status = 'REJECTED'
            AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND invalidated_reason IS NULL
            AND task_id IS NULL AND evaluation_id IS NULL AND final_feedback IS NULL
            AND final_title IS NOT NULL AND final_instructions IS NOT NULL)
        OR (scene = 'SUBMISSION_FEEDBACK' AND status = 'ACCEPTED'
            AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND invalidated_reason IS NULL
            AND evaluation_id IS NOT NULL AND task_id IS NULL
            AND final_title IS NULL AND final_instructions IS NULL
            AND final_feedback IS NOT NULL AND btrim(final_feedback) <> '')
        OR (scene = 'SUBMISSION_FEEDBACK' AND status = 'REJECTED'
            AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND invalidated_reason IS NULL
            AND evaluation_id IS NULL AND task_id IS NULL
            AND final_title IS NULL AND final_instructions IS NULL
            AND final_feedback IS NOT NULL AND btrim(final_feedback) <> '')
        OR (status = 'INVALIDATED'
            AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND invalidated_reason IS NOT NULL
            AND task_id IS NULL AND evaluation_id IS NULL
            AND final_title IS NULL AND final_instructions IS NULL AND final_feedback IS NULL)
    );

ALTER TABLE agent_draft
    ADD CONSTRAINT fk_agent_draft_target_task
        FOREIGN KEY (course_id, target_task_id) REFERENCES course_task (course_id, id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_agent_draft_student
        FOREIGN KEY (student_id) REFERENCES sys_user (id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_agent_draft_submission
        FOREIGN KEY (course_id, submission_id) REFERENCES course_task_submission (course_id, id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_agent_draft_evaluation
        FOREIGN KEY (course_id, evaluation_id) REFERENCES course_task_evaluation (course_id, id) ON DELETE RESTRICT;

CREATE INDEX idx_agent_draft_feedback_target
    ON agent_draft (course_id, created_by, scene, target_task_id, submission_id, status, id DESC);
