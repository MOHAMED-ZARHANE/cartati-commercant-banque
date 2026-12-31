-- CFL-46 : sortir un paiement de EN_ATTENTE, même après un redémarrage du service.
ALTER TABLE payments ADD COLUMN next_check_at timestamp with time zone;
ALTER TABLE payments ADD COLUMN cancellation_reason varchar(20);
ALTER TABLE payments ADD COLUMN cancellation_requested_at timestamp with time zone;

-- Les paiements déjà en attente sont contrôlés dès le premier passage
UPDATE payments SET next_check_at = updated_at WHERE status = 'EN_ATTENTE';

CREATE INDEX payments_next_check_idx ON payments (status, next_check_at);
