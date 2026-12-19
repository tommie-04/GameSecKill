"""End-to-end test against an isolated, running GameSecKill Compose stack."""
import json
import sys
import time
import urllib.request
import uuid

base = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:18081"


def request(path, token=None, body=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = token
    req = urllib.request.Request(base + "/api" + path, headers=headers,
                                 data=json.dumps(body).encode() if body is not None else None)
    with urllib.request.urlopen(req, timeout=20) as response:
        if path == "/support/chat":
            return response.read().decode()
        return json.load(response)


def data(path, token=None, body=None):
    result = request(path, token, body)
    assert result["success"], (path, result)
    return result.get("data")


def until(action, check, timeout=40):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        result = action()
        if check(result):
            return result
        time.sleep(.5)
    raise AssertionError("Timed out waiting for async state")


assert len(data("/skins")) == 7
assert len(data("/skin-campaigns")) == 4
assert data("/skins/1001")["skinId"] == 1001
assert len(data("/skin-campaigns/102")["skins"]) >= 2
assert not request("/skins/99999999")["success"]
print("Catalog: 7 skins, 4 campaigns, details and empty result OK")

player = data("/user/guest", body={})
other = data("/user/guest", body={})
assert data("/user/me", player)["id"] != data("/user/me", other)["id"]
ids = [data("/skin-campaigns/102/claims", player, {}) for _ in range(2)]
assert ids[0] != ids[1]
until(lambda: data("/orders", player), lambda orders: all(i in {o["id"] for o in orders} for i in ids))
assert not data("/orders", other)
assert not request("/orders/" + ids[0], other)["success"]
for rid in ids:
    data("/orders/" + rid + "/pay", player, {})
wallet = until(lambda: data("/coupons", player), lambda coupons: all(i in {c["id"] for c in coupons} for i in ids))
print("Distinct guests, same-player repeat claims, Kafka orders and paid vouchers OK")

checkout = str(uuid.uuid4())
cart = {"skinIds": [1001, 1002], "couponId": ids[0], "checkoutId": checkout}
assert not request("/cart/quote", other, cart)["success"]
assert not request("/cart/quote", player, {**cart, "skinIds": [1001]})["success"]
quote = data("/cart/quote", player, cart)
assert quote["subtotal"] == 21800 and quote["discount"] == 6000 and quote["payable"] == 15800, quote
first = data("/cart/checkout", player, cart)
second = data("/cart/checkout", player, cart)
assert first["id"] == second["id"] == checkout
assert not request("/cart/checkout", player, {**cart, "checkoutId": str(uuid.uuid4())})["success"]
assert len(data("/cart/purchases", player)) == 1
assert not data("/cart/purchases", other)
print("Cross-skin checkout: ¥218 - ¥60 = ¥158; ownership, replay and reuse checks OK")

chat = request("/support/chat", player, {"message": "我的订单", "conversationId": str(uuid.uuid4())})
assert "data:" in chat
chunks = [json.loads(line[5:])["text"] for line in chat.splitlines() if line.startswith("data:")]
assert any("订单" in chunk for chunk in chunks)
print("Support SSE answer:", chat.replace("\n", " ")[:200])
assert "PAID" in chat or "已支付" in chat or "付款" in chat
print("STORE FRONT SMOKE PASSED")
