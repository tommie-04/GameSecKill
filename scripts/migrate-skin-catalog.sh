#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
query() {
    docker compose exec -T mysql-campaign sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -BN -u"$MYSQL_USER" "$MYSQL_DATABASE" "$@"' sh "$@"
}
if [ "$(query -e "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='skin_campaign' AND column_name='game_id'")" = 1 ]; then
    docker compose stop web gateway campaign
    if [ "$(query -e "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='skin_campaign' AND column_name='skin_id'")" = 0 ]; then
        query -e 'ALTER TABLE skin_campaign ADD COLUMN skin_id BIGINT UNSIGNED NULL'
    fi
    query <<'SQL'
UPDATE skin_campaign c JOIN (
    SELECT skin_name, 1000 + DENSE_RANK() OVER (ORDER BY first_id) AS skin_id
    FROM (SELECT skin_name, MIN(id) AS first_id FROM skin_campaign GROUP BY skin_name) names
) s ON c.skin_name=s.skin_name SET c.skin_id=s.skin_id;
ALTER TABLE skin_campaign MODIFY skin_id BIGINT UNSIGNED NOT NULL,
    ADD INDEX idx_campaign_skin (skin_id), DROP INDEX idx_campaign_game,
    DROP COLUMN game_id, DROP COLUMN game_name;
SQL
fi
