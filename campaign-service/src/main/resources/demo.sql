SET NAMES utf8mb4;
START TRANSACTION;

INSERT INTO skin_campaign (id, game_id, game_name, skin_name, title, sub_title, rules, discount_value, stock, end_time)
VALUES (101, 1, '星环前线', '星轨守望者', '星轨守望者限时券', '星环前线 · 先锋系列',
        '适用于星轨守望者皮肤，每个账号限领一张。', 10000, 50, CURRENT_TIMESTAMP + INTERVAL 30 DAY),
       (102, 1, '星环前线', '余烬突袭者', '余烬突袭者限时券', '星环前线 · 余烬系列',
        '适用于余烬突袭者皮肤，每个账号限领一张。', 10000, 30, CURRENT_TIMESTAMP + INTERVAL 30 DAY),
       (103, 2, '霓虹竞速', '紫电幻影', '紫电幻影限时券', '霓虹竞速 · 幻影系列',
        '适用于紫电幻影皮肤，每个账号限领一张。', 10000, 40, CURRENT_TIMESTAMP + INTERVAL 30 DAY);

COMMIT;
