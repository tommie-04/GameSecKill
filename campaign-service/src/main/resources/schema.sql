CREATE TABLE IF NOT EXISTS skin_campaign (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    skin_id BIGINT UNSIGNED NOT NULL,
    skin_name VARCHAR(80) NOT NULL,
    title VARCHAR(128) NOT NULL,
    sub_title VARCHAR(255) NOT NULL,
    rules VARCHAR(500) NOT NULL,
    discount_value BIGINT UNSIGNED NOT NULL COMMENT 'Discount in cents',
    stock INT NOT NULL,
    begin_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    end_time TIMESTAMP NOT NULL,
    PRIMARY KEY (id),
    KEY idx_campaign_skin (skin_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
