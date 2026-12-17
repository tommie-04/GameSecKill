"""Run after both outboxes and Kafka consumers have drained."""
import subprocess


def rows(service, sql):
    result = subprocess.check_output([
        'docker', 'compose', 'exec', '-T', 'mysql-' + service, 'sh', '-c',
        'MYSQL_PWD="$MYSQL_PASSWORD" mysql -BN -u"$MYSQL_USER" "$MYSQL_DATABASE" -e "$1"',
        'sh', sql
    ], text=True)
    return [line.split('\t') for line in result.splitlines()]


allocation = dict(rows('campaign', 'SELECT id,stock FROM skin_campaign'))
stock = rows('coupon', """
    SELECT s.campaign_id,s.stock,COUNT(IF(r.state='RESERVED',1,NULL)),
           COUNT(IF(r.state='ISSUED',1,NULL))
    FROM campaign_stock s LEFT JOIN reservation r ON r.campaign_id=s.campaign_id
    GROUP BY s.campaign_id,s.stock
""")
errors = []
print('campaign remaining reserved issued initial')
for campaign, remaining, reserved, issued in stock:
    initial = allocation.pop(campaign, None)
    print(campaign, remaining, reserved, issued, initial)
    if str(sum(map(int, (remaining, reserved, issued)))) != initial:
        errors.append(('stock', campaign))
errors.extend(('missing stock', c) for c in allocation)
orders = {rid: record for rid, *record in rows('order', 'SELECT id,user_id,campaign_id,state FROM purchase_order')}
states = {'RESERVED': 'PENDING', 'ISSUED': 'PAID', 'CLOSED': 'CLOSED'}
for rid, user, campaign, state, claim, event in rows('coupon', """
    SELECT r.id,r.user_id,r.campaign_id,r.state,c.id,e.id FROM reservation r
    LEFT JOIN outbox e ON e.reservation_id=r.id AND e.topic='coupon.reserved'
    LEFT JOIN coupon_claim c ON c.id=r.id AND c.user_id=r.user_id AND c.campaign_id=r.campaign_id
"""):
    order = orders.pop(rid, None)
    # Imported free claims have no payment record.
    imported = state == 'ISSUED' and event == 'NULL' and order is None
    if not imported and order != [user, campaign, states[state]]:
        errors.append(('state', rid, order, state))
    if (state == 'ISSUED') != (claim != 'NULL'):
        errors.append(('claim', rid))
errors.extend(('missing reservation', rid) for rid in orders)
errors.extend(rows('coupon', 'SELECT user_id,campaign_id,COUNT(*) FROM coupon_claim GROUP BY user_id,campaign_id HAVING COUNT(*)>1'))
for service in ('coupon', 'order'):
    pending = rows(service, 'SELECT COUNT(*) FROM outbox WHERE sent_at IS NULL')[0][0]
    print(service, 'unsent', pending)
    if pending != '0':
        errors.append(('outbox', service, pending))
if errors:
    raise SystemExit(str(errors))
