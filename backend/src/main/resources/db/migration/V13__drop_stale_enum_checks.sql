-- Databases first created by Hibernate's schema generator (before Flyway took over) carry CHECK
-- constraints that list the enum values that existed back then. Newer values (WEIGHTED split type,
-- EXPENSE_DISPUTED / BILL_STARTED notifications, ...) were rejected with a 500. Enum values are
-- validated by the application, so the constraints are dropped. Fresh databases never had them,
-- hence IF EXISTS.
ALTER TABLE expenses DROP CONSTRAINT IF EXISTS expenses_split_type_check;
ALTER TABLE recurring_expense_templates DROP CONSTRAINT IF EXISTS recurring_expense_templates_split_type_check;
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
