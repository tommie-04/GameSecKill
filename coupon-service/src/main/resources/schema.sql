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
    active_user BIGINT GENERATED ALWAYS AS (IF(state='CLOSED',NULL,user_id)) STORED,
    UNIQUE KEY active_claim(campaign_id, active_user)
);
CREATE TABLE IF NOT EXISTS coupon_claim (
    id BIGINT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    campaign_id BIGINT NOT NULL,
    issued_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    used_at TIMESTAMP NULL,
    UNIQUE KEY issued_once(user_id,campaign_id)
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
