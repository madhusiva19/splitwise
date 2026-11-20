-- Edit history and undo: deleting an expense now hides it (so it can be restored) instead of
-- removing the row, and every create / edit / delete / restore is logged with who did it.
ALTER TABLE expenses ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE expenses ADD COLUMN deleted_by VARCHAR(255);
ALTER TABLE expenses ADD CONSTRAINT fk_expenses_deleted_by FOREIGN KEY (deleted_by) REFERENCES users (id);
CREATE INDEX idx_expenses_group_deleted ON expenses (group_id, deleted_at);

CREATE TABLE expense_history (
    id         VARCHAR(255) NOT NULL PRIMARY KEY,
    expense_id VARCHAR(255) NOT NULL,
    actor_id   VARCHAR(255) NOT NULL,
    action     VARCHAR(20) NOT NULL,
    summary    VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_expense_history_expense FOREIGN KEY (expense_id) REFERENCES expenses (id),
    CONSTRAINT fk_expense_history_actor FOREIGN KEY (actor_id) REFERENCES users (id)
);
CREATE INDEX idx_expense_history_expense ON expense_history (expense_id, created_at);
