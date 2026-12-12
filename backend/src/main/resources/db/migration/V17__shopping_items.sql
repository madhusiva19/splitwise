-- Shared shopping list for a group (household and travel groups).
CREATE TABLE shopping_items (
    id           VARCHAR(36)  PRIMARY KEY,
    group_id     VARCHAR(36)  NOT NULL REFERENCES groups (id),
    name         VARCHAR(100) NOT NULL,
    quantity     VARCHAR(30),
    added_by     VARCHAR(36)  NOT NULL REFERENCES users (id),
    assigned_to  VARCHAR(36)  REFERENCES users (id),
    bought       BOOLEAN      NOT NULL DEFAULT FALSE,
    bought_by    VARCHAR(36)  REFERENCES users (id),
    bought_at    TIMESTAMP WITH TIME ZONE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_shopping_items_group ON shopping_items (group_id);
