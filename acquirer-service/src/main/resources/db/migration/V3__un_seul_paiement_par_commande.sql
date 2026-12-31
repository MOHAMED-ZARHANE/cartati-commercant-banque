-- CFL-47 : la base refuse deux paiements en cours pour la même commande, même si le code Java a un bug.
-- active_order_id contient la commande tant que le paiement compte. Il est vidé après un refus ou une annulation,
-- et UNIQUE accepte plusieurs lignes vides : le client peut donc essayer encore.
ALTER TABLE payments ADD COLUMN active_order_id uuid;
UPDATE payments SET active_order_id = order_id WHERE status NOT IN ('REFUSEE', 'ANNULEE');
ALTER TABLE payments ADD CONSTRAINT payments_one_active_per_order UNIQUE (active_order_id);
