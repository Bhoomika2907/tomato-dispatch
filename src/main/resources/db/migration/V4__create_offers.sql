CREATE TABLE offers (
    id         UUID        PRIMARY KEY,
    order_id   UUID        NOT NULL REFERENCES orders (id),
    rider_id   UUID        NOT NULL REFERENCES riders (user_id),
    status     VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);

-- Safety net: even if the Java code has a bug, the database refuses a second open or accepted offer.
CREATE UNIQUE INDEX one_open_offer ON offers (order_id) WHERE status = 'PENDING';
CREATE UNIQUE INDEX one_accepted_offer ON offers (order_id) WHERE status = 'ACCEPTED';

CREATE INDEX offers_by_order ON offers (order_id);
CREATE INDEX open_offers_by_rider ON offers (rider_id) WHERE status = 'PENDING';
