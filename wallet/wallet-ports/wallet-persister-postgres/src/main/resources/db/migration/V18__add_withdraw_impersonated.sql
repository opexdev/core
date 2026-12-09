ALTER TABLE withdraws ADD COLUMN impersonated BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE reserved_transfer ADD COLUMN type VARCHAR(25) NOT NULL DEFAULT 'INDIVIDUAL';

-- applicator exists only since V17, so older admin swaps are found by their transaction,
-- whose transfer_ref ends with '<reserve_number>-withdraw' (36 + 9 characters)
UPDATE reserved_transfer
SET type = 'IMPERSONATED'
WHERE applicator IS NOT NULL
   OR reserve_number IN (SELECT left(right(transfer_ref, 45), 36)
                         FROM transaction
                         WHERE transfer_category = 'IMPERSONATED_PURCHASE_FINALIZED'
                           AND transfer_ref LIKE '%-withdraw');

-- impersonation is kept only in transaction.transfer_category, the user's history shows a plain swap
UPDATE user_transaction SET category = 'SWAP' WHERE category = 'IMPERSONATED_SWAP';
