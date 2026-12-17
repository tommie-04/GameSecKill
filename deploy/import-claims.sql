-- Run once on an empty schemas without demo data before starting Redis warmup.
START TRANSACTION;
INSERT INTO user_db.tb_user SELECT * FROM gameseckill.tb_user;
INSERT INTO user_db.tb_user_info SELECT * FROM gameseckill.tb_user_info;
INSERT INTO campaign_db.skin_campaign
SELECT c.*,s.stock+(SELECT COUNT(*) FROM gameseckill.coupon_claim q WHERE q.campaign_id=c.id),
       s.begin_time,s.end_time
FROM gameseckill.skin_campaign c JOIN gameseckill.campaign_stock s ON s.campaign_id=c.id;
INSERT INTO coupon_db.campaign_stock SELECT * FROM gameseckill.campaign_stock;
INSERT INTO coupon_db.coupon_claim(id,user_id,campaign_id,issued_at)
SELECT id,user_id,campaign_id,issued_at FROM gameseckill.coupon_claim;
INSERT INTO coupon_db.reservation(id,user_id,campaign_id,state)
SELECT id,user_id,campaign_id,'ISSUED' FROM gameseckill.coupon_claim;
COMMIT;
