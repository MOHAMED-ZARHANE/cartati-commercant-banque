-- CFL-65 : l'espace commerçant.
CREATE TABLE merchants (
    id            uuid PRIMARY KEY,
    name          varchar(100) NOT NULL,
    -- Compte COMMERCANT de user-service. Vide tant qu'un ADMIN ne l'a pas choisi.
    owner_user_id uuid UNIQUE
);

-- Même identifiant que bankati.merchant.id dans application.yml
INSERT INTO merchants (id, name) VALUES ('a0000000-0000-4000-8000-000000000001', 'Boutique Maroua');

-- Chaque vente appartient à un commerçant. La valeur par défaut sert seulement aux ventes déjà enregistrées.
ALTER TABLE payments ADD COLUMN merchant_id uuid NOT NULL
    DEFAULT 'a0000000-0000-4000-8000-000000000001' REFERENCES merchants (id);
ALTER TABLE payments ALTER COLUMN merchant_id DROP DEFAULT;

-- Rempli dès qu'on décide d'encaisser. clearing_date est la journée donnée par le switch.
ALTER TABLE payments ADD COLUMN capture_requested_at timestamp with time zone;
ALTER TABLE payments ADD COLUMN clearing_date date;

-- Dernière protection : une vente n'est jamais encaissée et annulée en même temps
ALTER TABLE payments ADD CONSTRAINT payments_capture_or_cancel
    CHECK (capture_requested_at IS NULL OR cancellation_requested_at IS NULL);

-- next_check_at sert maintenant aussi aux ventes acceptées (encaissement automatique à 22:30).
-- Les anciennes ventes ne partent pas toutes seules : elles attendent le bouton du commerçant.
UPDATE payments SET next_check_at = NULL WHERE status <> 'EN_ATTENTE';

CREATE INDEX payments_merchant_idx ON payments (merchant_id, created_at);
