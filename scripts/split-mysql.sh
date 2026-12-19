#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
project=${COMPOSE_PROJECT_NAME:-gameseckill}
source_db="${project}-mysql-1"
services=(user campaign coupon order)
old() {
    docker exec "$source_db" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec "$@"' sh "$@"
}
for name in "${services[@]}"; do
    if docker volume inspect "${project}_mysql-$name" >/dev/null 2>&1; then
        echo "Target volume mysql-$name already exists. Migration requires fresh volumes." >&2
        exit 1
    fi
    old mysql -uroot "${name}_db" -e 'SHOW TABLES'
done
docker compose stop web gateway user campaign coupon order support
docker compose up -d --wait mysql-user mysql-campaign mysql-coupon mysql-order
for name in "${services[@]}"; do
    database="${name}_db"
    target() {
        docker compose exec -T "mysql-$name" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u"$MYSQL_USER" "$MYSQL_DATABASE" -N "$@"' sh "$@"
    }
    {
        echo 'START TRANSACTION;'
        case "$name" in
            campaign)
                echo 'DROP TABLE campaign_skin, catalog_invalidation, skin_campaign, skin;'
                old mysqldump -uroot --no-data --set-gtid-purged=OFF "$database" || exit 1
                ;;
            coupon)
                echo 'DROP TABLE IF EXISTS skin_purchase, outbox, coupon_claim, reservation, campaign_stock;'
                old mysqldump -uroot --no-data --set-gtid-purged=OFF "$database" || exit 1
                ;;
        esac
        old mysqldump -uroot --single-transaction --set-gtid-purged=OFF --no-create-info --skip-add-locks --skip-disable-keys --complete-insert "$database" || exit 1
        echo 'COMMIT;'
    } | target
    for table in $(old mysql -uroot -N "$database" -e 'SHOW TABLES'); do
        sql="SELECT COUNT(*) FROM $table; CHECKSUM TABLE $table EXTENDED;"
        original=$(old mysql -uroot -N "$database" -e "$sql")
        migrated=$(target -e "$sql")
        echo "$migrated"
        [[ "$original" == "$migrated" ]] || exit 1
    done
done
docker stop "$source_db"
