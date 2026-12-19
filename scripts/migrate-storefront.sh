#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
query() {
    service=$1; shift
    docker compose exec -T "mysql-$service" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -BN -u"$MYSQL_USER" "$MYSQL_DATABASE" "$@"' sh "$@"
}
column() {
    query "$1" -e "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='$2' AND column_name='$3'"
}
legacy_catalog=$(column campaign skin_campaign skin_id)
legacy_coupon=$(column coupon reservation active_user)
guest_phone=$(query user -e "SELECT is_nullable FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='tb_user' AND column_name='phone'")
if [ "$legacy_catalog" = 0 ] && [ "$legacy_coupon" = 0 ] && [ "$guest_phone" = YES ]; then
    exit 0
fi
docker compose stop web gateway campaign coupon order support user
if [ "$guest_phone" = NO ]; then
    query user -e 'ALTER TABLE tb_user MODIFY phone VARCHAR(11) NULL'
fi
if [ "$legacy_catalog" = 1 ]; then
    query campaign < campaign-service/src/main/resources/schema.sql
    query campaign <<'SQL'
INSERT IGNORE INTO skin(id,name,price,rarity)
SELECT skin_id, MIN(skin_name), 9900, '史诗' FROM skin_campaign GROUP BY skin_id;
INSERT IGNORE INTO campaign_skin(campaign_id,skin_id) SELECT id,skin_id FROM skin_campaign;
ALTER TABLE skin_campaign
    ADD COLUMN min_spend BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD COLUMN min_quantity INT UNSIGNED NOT NULL DEFAULT 1,
    DROP INDEX idx_campaign_skin, DROP COLUMN skin_id, DROP COLUMN skin_name;
SQL
    # Update the four demo offers without resetting existing stock or sale windows.
    python3 - <<'PY' | query campaign
from pathlib import Path
sql=Path('campaign-service/src/main/resources/demo.sql').read_text()
sql=sql.replace("11900,'传说');", "11900,'传说') ON DUPLICATE KEY UPDATE name=VALUES(name),price=VALUES(price),rarity=VALUES(rarity);")
sql=sql.replace("60,NOW()+INTERVAL 30 DAY);", "60,NOW()+INTERVAL 30 DAY) ON DUPLICATE KEY UPDATE title=VALUES(title),sub_title=VALUES(sub_title),rules=VALUES(rules),discount_value=VALUES(discount_value),min_spend=VALUES(min_spend),min_quantity=VALUES(min_quantity);")
sql=sql.replace("INSERT INTO campaign_skin", "INSERT IGNORE INTO campaign_skin")
print(sql)
PY
fi
if [ "$legacy_coupon" = 1 ]; then
    query coupon <<'SQL'
ALTER TABLE reservation DROP INDEX active_claim, DROP COLUMN active_user, ADD INDEX campaign_reservations(campaign_id,state);
ALTER TABLE coupon_claim DROP INDEX issued_once, ADD INDEX user_coupons(user_id,issued_at);
SQL
    # Recover legacy orphan pre-deductions. Existing active reservations are restored from MySQL on startup.
    docker compose exec -T redis redis-cli EVAL "
      for _,marker in ipairs(redis.call('ZRANGE','gameseckill:pending',0,-1)) do
        local campaign,user,id = string.match(marker,'^(%d+):(%d+):(%d+)$')
        if campaign and redis.call('HGET','gameseckill:paid:owners:'..campaign,user) == id then
          redis.call('HSET','gameseckill:paid:reservations:'..campaign,id,user)
        end
      end
      return 1" 0 >/dev/null
    docker compose exec -T redis redis-cli --scan --pattern 'gameseckill:paid:owners:*' |
        while IFS= read -r key; do docker compose exec -T redis redis-cli DEL "$key" </dev/null >/dev/null; done
fi
query coupon < coupon-service/src/main/resources/schema.sql
query campaign -e "SELECT CONCAT('INSERT IGNORE INTO campaign_stock VALUES(', id, ',', stock, ',', QUOTE(begin_time), ',', QUOTE(end_time), ');') FROM skin_campaign WHERE id=104" | query coupon
