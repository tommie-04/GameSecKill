CREATE TABLE IF NOT EXISTS campaign_stock (
    campaign_id BIGINT PRIMARY KEY,
    stock INT UNSIGNED NOT NULL,
    begin_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP NOT NULL
);
CREATE TABLE IF NOT EXISTS reservation (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    campaign_id BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'RESERVED',
    KEY campaign_reservations(campaign_id,state)
);
CREATE TABLE IF NOT EXISTS coupon_claim (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    campaign_id BIGINT NOT NULL,
    issued_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    used_at TIMESTAMP NULL,
    KEY user_coupons(user_id,issued_at)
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

CREATE TABLE IF NOT EXISTS skin_purchase (
    id CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    coupon_id BIGINT NULL,
    skin_ids VARCHAR(500) NOT NULL,
    subtotal BIGINT NOT NULL,
    discount BIGINT NOT NULL,
    payable BIGINT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    KEY user_purchases(user_id,created_at)
);
