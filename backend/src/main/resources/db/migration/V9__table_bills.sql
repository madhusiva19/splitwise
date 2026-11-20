-- Live bill-splitting at the table: one member enters a bill, the others claim items live.
-- When the bill is finalized it becomes an ordinary EXACT-split expense (expense_id).
CREATE TABLE table_bills (
    id           VARCHAR(255) NOT NULL PRIMARY KEY,
    group_id     VARCHAR(255) NOT NULL,
    created_by   VARCHAR(255) NOT NULL,
    title        VARCHAR(255) NOT NULL,
    extra_amount NUMERIC(12, 2) NOT NULL DEFAULT 0,
    status       VARCHAR(20) NOT NULL,
    expense_id   VARCHAR(255),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_table_bills_group FOREIGN KEY (group_id) REFERENCES groups (id),
    CONSTRAINT fk_table_bills_creator FOREIGN KEY (created_by) REFERENCES users (id)
);
CREATE INDEX idx_table_bills_group_status ON table_bills (group_id, status);

CREATE TABLE table_bill_items (
    id       VARCHAR(255) NOT NULL PRIMARY KEY,
    bill_id  VARCHAR(255) NOT NULL,
    label    VARCHAR(255) NOT NULL,
    price    NUMERIC(12, 2) NOT NULL,
    position INT NOT NULL,
    CONSTRAINT fk_table_bill_items_bill FOREIGN KEY (bill_id) REFERENCES table_bills (id)
);
CREATE INDEX idx_table_bill_items_bill ON table_bill_items (bill_id);

CREATE TABLE table_bill_claims (
    id      VARCHAR(255) NOT NULL PRIMARY KEY,
    item_id VARCHAR(255) NOT NULL,
    user_id VARCHAR(255) NOT NULL,
    CONSTRAINT fk_table_bill_claims_item FOREIGN KEY (item_id) REFERENCES table_bill_items (id),
    CONSTRAINT fk_table_bill_claims_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uk_table_bill_claims UNIQUE (item_id, user_id)
);
