# GameSecKill Storefront · 2026-12-19

## Confirmed scope

- One original game, seven skin products, four promotion campaigns. Campaigns can apply to several skins, and each skin can participate in several campaigns.
- Players can browse immediately. Each browser obtains a separate server-issued guest session. Orders, coupon wallets and chat history remain scoped to that session.
- A player can obtain multiple coupons from the same campaign, subject to available stock and the existing two-level rate limit. Each reservation ID is independently processed, released and issued once.
- Retain the simulated voucher purchase and payment flow. The skin cart supports adding/removing distinct skins, server-side quotes, one owned unused coupon per checkout, minimum eligible subtotal and number of eligible skins, and simulated checkout.
- The checkout consumes a coupon and records the skin purchase in one coupon DB transaction. No actual payment provider or game entitlement delivery.
- Customer service uses LangChain4j and Qwen via Function Calling: list campaigns, get a campaign, get a skin, query current player's orders and coupons, and query claim status. Retain Redis conversation memory and SSE. With no configured model key, the storefront clearly labels local read-only tool demo mode.
- Retain Caffeine + Redis, negative entries, logical expiration, and refresh leases for catalog and detail reads. Rule changes delete affected entries, notify peers and retry failed deletions through Kafka.

## Demo offers

All voucher orders cost ¥9.90.

|ID|Offer|Eligibility|Stock|
|--|--|--|--:|
|101|¥30 off|¥100 eligible subtotal|50|
|102|¥60 off|At least 2 eligible skins|30|
|103|¥100 off|¥300 eligible subtotal|40|
|104|¥20 off|One eligible skin|60|

## Acceptance

- Seven distinct products, four campaign records, matching campaign stock across services; campaign and skin lookups support one-to-many and missing IDs.
- Guest sessions isolate two browsers. No phone or login modal is needed.
- Concurrent requests cannot exceed stock. Two separate reservations for the same user/campaign can succeed; duplicate Kafka delivery or close releases only the matching reservation.
- Cart quote derives prices and coupon rules from current catalog data. Ineligible, another player’s or used coupons cannot reduce checkout price; repeating the same checkout identifier returns the same purchase.
- Agent calls actual business APIs for catalog and private order state. Tests simulate the model protocol; real provider requires a configured key.
- Build, integration tests, migration, and Chinese/English documentation updated before push.
