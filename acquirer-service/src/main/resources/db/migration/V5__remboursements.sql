-- CFL-66 : rembourser tout ou une partie d'une vente encaissée.
CREATE TABLE refunds (
    -- Créé par l'écran du commerçant : un double clic envoie deux fois le même, et ne rembourse qu'une fois
    id             uuid PRIMARY KEY,
    transaction_id uuid                     NOT NULL REFERENCES payments (transaction_id),
    amount         numeric(15, 2)           NOT NULL CHECK (amount > 0),
    status         varchar(10)              NOT NULL CHECK (status IN ('EN_ATTENTE', 'EFFECTUE', 'REFUSE')),
    -- Journée donnée par le switch. Elle sert au relevé du commerçant (CFL-67)
    clearing_date  date,
    requested_at   timestamp with time zone NOT NULL,
    next_check_at  timestamp with time zone,
    CONSTRAINT refunds_done_with_date CHECK ((status = 'EFFECTUE') = (clearing_date IS NOT NULL))
);

CREATE INDEX refunds_transaction_idx ON refunds (transaction_id);
CREATE INDEX refunds_next_check_idx ON refunds (status, next_check_at);

-- Total des remboursements confirmés. La base refuse de rendre plus que ce que le client a payé.
ALTER TABLE payments ADD COLUMN refunded_total numeric(15, 2) NOT NULL DEFAULT 0;
ALTER TABLE payments ADD CONSTRAINT payments_refund_limit
    CHECK (refunded_total >= 0 AND refunded_total <= amount);
ALTER TABLE payments ADD CONSTRAINT payments_fully_refunded
    CHECK ((status = 'REMBOURSEE') = (refunded_total = amount));
