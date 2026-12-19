#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mvn -B -ntp clean package -DskipTests
npm --prefix frontend ci
npm --prefix frontend run build
docker compose up -d --wait mysql-user mysql-campaign mysql-coupon mysql-order redis nacos kafka
./scripts/migrate-skin-catalog.sh
./scripts/migrate-storefront.sh
docker compose up -d --force-recreate gateway user campaign coupon order support web
for attempt in $(seq 1 90); do
    if curl -fsS --max-time 3 "http://127.0.0.1:${WEB_PORT:-8080}/api/skin-campaigns" 2>/dev/null | grep -q '"success":true'; then
        echo "GameSecKill http://127.0.0.1:${WEB_PORT:-8080}/"
        exit 0
    fi
    sleep 2
done
docker compose ps -a
exit 1
