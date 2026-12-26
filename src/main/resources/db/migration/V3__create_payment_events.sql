CREATE TABLE payment_events (
                                event_id    VARCHAR(200)   PRIMARY KEY,
                                order_id    UUID           NOT NULL REFERENCES orders (id),
                                amount      NUMERIC(12, 2) NOT NULL,
                                received_at TIMESTAMPTZ    NOT NULL
);