-- Flyway lance ce fichier une seule fois. Pour changer une table plus tard, ajouter un fichier V2.

CREATE TABLE products (
    id          uuid PRIMARY KEY,
    name        varchar(100)   NOT NULL,
    description varchar(300)   NOT NULL,
    price       numeric(15, 2) NOT NULL CHECK (price > 0)
);

CREATE TABLE orders (
    id         uuid PRIMARY KEY,
    total      numeric(15, 2)           NOT NULL CHECK (total > 0),
    created_at timestamp with time zone NOT NULL
);

CREATE TABLE order_lines (
    order_id     uuid           NOT NULL REFERENCES orders (id),
    line_number  integer        NOT NULL,
    product_name varchar(100)   NOT NULL,
    unit_price   numeric(15, 2) NOT NULL,
    quantity     integer        NOT NULL,
    PRIMARY KEY (order_id, line_number)
);

-- Pas de colonne pour le numéro de carte ni le CVV : on garde seulement masked_pan.
-- refusal_code n'a pas de liste fixe, pour pouvoir ajouter un code de refus sans toucher à la base.
CREATE TABLE payments (
    transaction_id             uuid PRIMARY KEY,
    order_id                   uuid                     NOT NULL REFERENCES orders (id),
    amount                     numeric(15, 2)           NOT NULL CHECK (amount > 0),
    masked_pan                 varchar(16)              NOT NULL,
    status                     varchar(20)              NOT NULL
        CHECK (status IN ('EN_ATTENTE', 'AUTORISEE', 'REFUSEE', 'ANNULEE', 'CAPTUREE', 'REMBOURSEE')),
    refusal_code               varchar(30),
    authorization_code         varchar(6),
    authentication_id          uuid,
    authorization_requested_at timestamp with time zone,
    created_at                 timestamp with time zone NOT NULL,
    updated_at                 timestamp with time zone NOT NULL,
    version                    bigint                   NOT NULL
);

CREATE INDEX payments_order_idx ON payments (order_id);
