-- Household chores. A chore is one row; marking a repeating chore done records a completion
-- and moves the row on to its next due date (and, if rotate is set, to the next person).
CREATE TABLE chores (
    id           VARCHAR(36)  PRIMARY KEY,
    group_id     VARCHAR(36)  NOT NULL REFERENCES groups (id),
    title        VARCHAR(100) NOT NULL,
    assigned_to  VARCHAR(36)  REFERENCES users (id),
    due_date     DATE,
    repeat_rule  VARCHAR(10)  NOT NULL DEFAULT 'NONE',
    rotate       BOOLEAN      NOT NULL DEFAULT FALSE,
    done         BOOLEAN      NOT NULL DEFAULT FALSE,
    created_by   VARCHAR(36)  NOT NULL REFERENCES users (id),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_chores_group ON chores (group_id);

CREATE TABLE chore_completions (
    id            VARCHAR(36) PRIMARY KEY,
    chore_id      VARCHAR(36) NOT NULL REFERENCES chores (id),
    completed_by  VARCHAR(36) NOT NULL REFERENCES users (id),
    completed_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    due_date      DATE
);
CREATE INDEX idx_chore_completions_chore ON chore_completions (chore_id);
