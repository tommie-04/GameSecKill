#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -f "$tmp/bucket.lua"; rmdir "$tmp"' EXIT
unzip -p ~/.m2/repository/org/springframework/cloud/spring-cloud-gateway-server-webflux/5.0.5/*.jar '*request_rate_limiter.lua' > "$tmp/bucket.lua"
for mode in none source both; do
    key="probe:$(uuidgen)"
    accepted=0
    for i in {1..40}; do
        if [[ $mode != none ]]; then
            result=$(redis-cli -p "${REDIS_PORT:-6379}" --raw --eval "$tmp/bucket.lua" "$key:tokens" "$key:time" , 5 20 1000 1)
            [[ ${result:0:1} == 1 ]] || continue
        fi
        if [[ $mode == both ]]; then
            result=$(redis-cli -p "${REDIS_PORT:-6379}" --raw --eval coupon-service/src/main/resources/lua/limiter.lua "$key:window" , 10000 8 1000000 "$i")
            [[ $result == 1 ]] || continue
        fi
        accepted=$((accepted+1))
    done
    echo "$mode $accepted/40"
done
