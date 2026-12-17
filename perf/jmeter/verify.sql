SELECT s.campaign_id, s.stock, COUNT(CASE WHEN r.state='RESERVED' THEN 1 END) AS reserved,
       COUNT(CASE WHEN r.state='ISSUED' THEN 1 END) AS issued,
       s.stock + COUNT(CASE WHEN r.state IN ('ISSUED','RESERVED') THEN 1 END) AS accounted
FROM coupon_db.campaign_stock s LEFT JOIN coupon_db.reservation r ON s.campaign_id=r.campaign_id
GROUP BY s.campaign_id, s.stock;
SELECT user_id,campaign_id,COUNT(*) AS copies FROM coupon_db.coupon_claim
GROUP BY user_id,campaign_id HAVING COUNT(*)>1;
SELECT o.id,o.state,r.state FROM order_db.purchase_order o
LEFT JOIN coupon_db.reservation r ON r.id=o.id
WHERE r.id IS NULL OR (o.state='PAID' AND r.state<>'ISSUED')
   OR (o.state='CLOSED' AND r.state<>'CLOSED');
SELECT COUNT(*) AS unsent FROM (
  SELECT id FROM order_db.outbox WHERE sent_at IS NULL
  UNION ALL SELECT id FROM coupon_db.outbox WHERE sent_at IS NULL
) events;
