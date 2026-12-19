#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export MYSQL_PASSWORD=store-test WEB_PORT=18081
mvn -B -ntp package -DskipTests
npm --prefix frontend ci
npm --prefix frontend run build
docker compose -p gskstoretest -f compose.yaml -f deploy/compose.preview.yaml up -d --wait mysql-user mysql-campaign mysql-coupon mysql-order redis kafka nacos
docker compose -p gskstoretest -f compose.yaml -f deploy/compose.preview.yaml up -d --force-recreate gateway user campaign coupon order support web
echo "GameSecKill preview: http://127.0.0.1:18081/"
