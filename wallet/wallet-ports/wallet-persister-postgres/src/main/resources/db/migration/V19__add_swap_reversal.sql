ALTER TABLE reserved_transfer
    ADD COLUMN reversal_of VARCHAR(100) UNIQUE REFERENCES reserved_transfer (reserve_number),
    ADD CONSTRAINT valid_swap_reversal CHECK (reversal_of IS DISTINCT FROM reserve_number);
