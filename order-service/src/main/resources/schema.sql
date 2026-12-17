CREATE TABLE IF NOT EXISTS purchase_order (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    campaign_id BIGINT NOT NULL,
    amount INT NOT NULL DEFAULT 990,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3),
    expires_at TIMESTAMP(3) NOT NULL,
    paid_at TIMESTAMP(3) NULL,
    KEY expiration(state, expires_at),
    KEY purchases(user_id,created_at)
);
CREATE TABLE IF NOT EXISTS outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    topic VARCHAR(50) NOT NULL,
    reservation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    campaign_id BIGINT NOT NULL,
    sent_at TIMESTAMP NULL,
    UNIQUE KEY once_per_event(topic,reservation_id),
    KEY pending(sent_at,id)
);
