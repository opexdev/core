ALTER TABLE bank_account RENAME COLUMN name TO title;
ALTER TABLE bank_account ADD COLUMN IF NOT EXISTS owner_name VARCHAR(255);
