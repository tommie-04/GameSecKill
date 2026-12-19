-- Run once on an empty schemas without demo data before starting Redis warmup.
START TRANSACTION;
INSERT INTO user_db.tb_user SELECT * FROM gameseckill.tb_user;
INSERT INTO user_db.tb_user_info SELECT * FROM gameseckill.tb_user_info;
INSERT INTO campaign_db.skin(id,name,price,rarity)
SELECT 1000 + DENSE_RANK() OVER (ORDER BY first_id), skin_name,9900,'史诗'
FROM (SELECT skin_name,MIN(id) AS first_id FROM gameseckill.skin_campaign GROUP BY skin_name) names;
INSERT INTO campaign_db.skin_campaign
    (id,title,sub_title,rules,discount_value,stock,begin_time,end_time)
SELECT c.id,c.title,c.sub_title,c.rules,c.discount_value,
       s.stock+(SELECT COUNT(*) FROM gameseckill.coupon_claim q WHERE q.campaign_id=c.id),
       s.begin_time,s.end_time
FROM gameseckill.skin_campaign c JOIN gameseckill.campaign_stock s ON s.campaign_id=c.id;
INSERT INTO campaign_db.campaign_skin
SELECT c.id,s.id FROM gameseckill.skin_campaign c JOIN campaign_db.skin s ON c.skin_name=s.name;
INSERT INTO coupon_db.campaign_stock SELECT * FROM gameseckill.campaign_stock;
INSERT INTO coupon_db.coupon_claim(id,user_id,campaign_id,issued_at)
SELECT id,user_id,campaign_id,issued_at FROM gameseckill.coupon_claim;
INSERT INTO coupon_db.reservation(id,user_id,campaign_id,state)
SELECT id,user_id,campaign_id,'ISSUED' FROM gameseckill.coupon_claim;
COMMIT;
