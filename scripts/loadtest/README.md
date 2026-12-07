# 压测脚本

两个脚本分工不同，**不要只跑一个就下结论**。

| 脚本 | 压的是什么 | 证明什么 |
|---|---|---|
| `oversell_api.mjs`（Node，零依赖） | 接口 `POST /api/c/appointments` 全链路 | 并发下只卖出 capacity 个号 |
| `loadtest_oversell.py`（Python，需 pymysql/redis） | MySQL 条件更新、Redis Lua 预扣两个组件 | 这两段代码自身无并发缺陷 |

完整环境、结果与结论见 **`docs/压测报告-号源并发.md`**。

## 准备测试号源

```sql
DELETE FROM pms_schedule WHERE time_slot = 'LOADTEST';
INSERT INTO pms_schedule (store_id, package_id, exam_date, time_slot, capacity, booked, version, status)
VALUES (1, 1, '2099-12-31', 'LOADTEST', 10, 0, 0, 1);
```

## 接口级（推荐）

```powershell
$env:BASE_URL="http://127.0.0.1:8080"; $env:ORDERS="20"; $env:STATE="state.json"
node scripts/loadtest/oversell_api.mjs prepare
# 把订单置为已支付（压测只关心约号这一段）：
# UPDATE oms_order SET status=1, pay_status=1, pay_time=NOW() WHERE order_no IN (...);
node scripts/loadtest/oversell_api.mjs attack
```

输出最后一行是 `RESULT_JSON:{...}`；成功数≠容量退出码 2，出现非「已约满」失败退出码 3。

## 组件级

```powershell
pip install pymysql redis
python scripts/loadtest/loadtest_oversell.py
```

## 注意

- **接口限流会先于业务生效**（`@RateLimit(appointment:create, 5 次/分钟/用户)`）。
  并发超过 5 时请用多用户分摊（每用户 ≤5 次），否则测到的是限流而不是超卖。
- 两个脚本都用 `LOADTEST` 标记造数据并自动清理，**不要在生产库上跑**。