-- Saldo VM (balance carried over from last month), read from the MediFox export like Soll, Ist and Saldo.
-- Nullable: older imports and files without it have none. Never calculated by the app.
ALTER TABLE month_balance ADD COLUMN saldo_vm numeric(7, 2);
