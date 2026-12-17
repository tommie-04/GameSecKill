"""Run against an isolated Compose stack with unused player IDs."""
import json
import os
import subprocess
import time
import urllib.request
import uuid

base = 'http://127.0.0.1:' + os.getenv('WEB_PORT', '8080') + '/api/'


def api(path, token, post=False):
    req = urllib.request.Request(base + path, headers={'Authorization': token,
                                 'Content-Type': 'application/json'}, data=b'{}' if post else None)
    with urllib.request.urlopen(req, timeout=15) as response:
        result = json.load(response)
    assert result['success'], result
    return result['data'] if 'data' in result else None


def wait(path, token, rid):
    for _ in range(200):
        if any(str(item['id']) == rid for item in api(path, token)):
            return
        time.sleep(.05)
    raise TimeoutError(path)


print('accepted_ms,ordered_ms,received_ms', flush=True)
for _ in range(10):
    token = uuid.uuid4().hex
    key = 'gameseckill:login:session:' + token
    subprocess.run(['docker', 'compose', 'exec', '-T', 'redis', 'redis-cli'],
                   input=f'HSET {key} id {uuid.uuid4().int % 10**14}\nEXPIRE {key} 120\n',
                   text=True, check=True, stdout=subprocess.DEVNULL)
    start = time.monotonic()
    rid = api('skin-campaigns/103/claims', token, True)
    accepted = time.monotonic()
    wait('orders', token, rid)
    ordered = time.monotonic()
    api('orders/' + rid + '/pay', token, True)
    wait('coupons', token, rid)
    print(*(round((t-start)*1000, 1) for t in (accepted, ordered, time.monotonic())), sep=',', flush=True)
