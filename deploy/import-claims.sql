-- Run once on an empty schemas without demo data before starting Redis warmup.
START TRANSACTION;
INSERT INTO user_db.tb_user SELECT * FROM gameseckill.tb_user;
INSERT INTO user_db.tb_user_info SELECT * FROM gameseckill.tb_user_info;
INSERT INTO campaign_db.skin_campaign
    (id, skin_id, skin_name, title, sub_title, rules, discount_value, stock, begin_time, end_time)
SELECT c.id, skins.skin_id, c.skin_name, c.title, c.sub_title, c.rules, c.discount_value,
       s.stock+(SELECT COUNT(*) FROM gameseckill.coupon_claim q WHERE q.campaign_id=c.id),
       s.begin_time,s.end_time
FROM gameseckill.skin_campaign c JOIN gameseckill.campaign_stock s ON s.campaign_id=c.id
JOIN (SELECT skin_name, 1000 + DENSE_RANK() OVER (ORDER BY first_id) AS skin_id
      FROM (SELECT skin_name, MIN(id) AS first_id FROM gameseckill.skin_campaign GROUP BY skin_name) names) skins
ON c.skin_name=skins.skin_name;
INSERT INTO coupon_db.campaign_stock SELECT * FROM gameseckill.campaign_stock;
INSERT INTO coupon_db.coupon_claim(id,user_id,campaign_id,issued_at)
SELECT id,user_id,campaign_id,issued_at FROM gameseckill.coupon_claim;
INSERT INTO coupon_db.reservation(id,user_id,campaign_id,state)
SELECT id,user_id,campaign_id,'ISSUED' FROM gameseckill.coupon_claim;
COMMIT;
