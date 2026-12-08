# 康检云 · 健康体检预约平台

[![CI](https://github.com/bitingly/kangjian-cloud/actions/workflows/ci.yml/badge.svg)](https://github.com/bitingly/kangjian-cloud/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-green)
![MyBatis-Plus](https://img.shields.io/badge/MyBatis--Plus-3.5.9-blue)
![MySQL](https://img.shields.io/badge/MySQL-8-4479A1)
![Redis](https://img.shields.io/badge/Redis-7-DC382D)
![Vue](https://img.shields.io/badge/Vue-3-42b883)

面向体检机构的预约与订单管理平台。客户浏览套餐、下单支付、选门店日期约号、到店出示签到码、查看报告；员工在管理端维护套餐与排班，前台核销签到并生成排队号，医生录入检查结果、审核出报告。

> 演示项目，数据均为虚构，不涉及真实医疗数据。

---

## 亮点

- **号源不超卖** — Redis 预扣当挡板、MySQL 条件更新做最终裁决。单号源实测 103 次/秒，Redis 10,367 次/秒，容量 100 被抢 1000 次仍卖出 100。
- **下单不重复** — 「客户 + 幂等键」唯一索引兜底，并发冲突在事务内用加锁读回查已有订单。
- **价格能解释** — 管理员写的 QLExpress 脚本按 `priority` 串成价格链，每条规则的「改前价 → 改后价」随整单快照落库。
- **超时关单可重领** — Redis ZSet + Lua 原子领取，MySQL 事务提交后才确认。消费者失联后租约到期可重领，Redis 任务丢失由 MySQL 定期扫描兜底。
- **退款不占数据库连接** — 渠道 HTTP 调用移出事务，三段状态机，请求号幂等，失败留痕。
- **缓存三防齐全** — 空值防穿透、TTL 抖动防雪崩、Redisson 互斥重建防击穿，Redis 异常整体降级直查库。
- **权限落到接口** — 用户→角色→菜单→权限点，前端藏按钮，手动构造请求照样 403。

---

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.9、QLExpress 4 |
| 数据 | MySQL 8、Redis 7（StringRedisTemplate + Redisson）、Flyway（V1→V26） |
| 安全 | JWT、认证 + 权限双拦截器、BCrypt、接口级 RBAC、注解式限流、登录防爆破 |
| 支付 | 支付宝沙箱（电脑网站支付）+ Mock 渠道 |
| 前端 | Vue 3、Element Plus、ECharts、Vite |
| 运维 | Actuator 健康检查（只探 DB 与 Redis）、Docker Compose |

---

## 目录

```
kangjian-cloud/
├── server/     后端：Spring Boot 3.5 + MyBatis-Plus（201 个类，约 1.5 万行）
├── web-c/      客户端：Vue 3 + Element Plus（14 个页面）
├── web-mis/    管理端：Vue 3 + Element Plus + ECharts（18 个页面）
└── deploy/     Docker Compose 编排与部署脚本
```

后端按业务域分包，每个域自带 `controller / service / mapper / entity / dto / vo`：`common` `config` `security` `auth` `customer` `product` `pricing` `cart` `order` `payment` `appointment` `checkin` `report` `exam` `admin`。

---

## 快速开始

### 1. 准备环境

JDK 17、MySQL 8、Redis、Node.js 18+

### 2. 建库

```sql
CREATE DATABASE kangjian_cloud DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_general_ci;
```

不用手动建表：启动时 Flyway 会执行 `server/src/main/resources/db/migration` 下的 26 个脚本，其中 `V2`、`V4`、`V11`、`V24` 写入演示数据（分类、套餐、门店、未来 7 天号源、优惠券、检查组与套餐关联）。管理端管理员账号在空库首次启动时由 `AdminAccountInitializer` 用 BCrypt 生成。

> 若 MIS 登录成功但侧边栏空白、点哪都提示无权限，是「先有 admin 账号、后加 RBAC」导致的角色缺失——`AdminAccountInitializer` 只在 `sys_user` 为空时建角色，账号已存在就直接 return。`V25` 专门修这种现状（建角色 + 授权 + 挂接，三步幂等），执行后权限快照 60 秒自愈。

### 3. 配置

```bash
cd server/src/main/resources
cp application-local.yml.example application-local.yml
```

`application-local.yml` 放本地密钥，已在 `.gitignore` 中。数据库与 Redis 连接可用环境变量覆盖（`DB_URL` / `DB_USER` / `DB_PASSWORD` / `REDIS_HOST`）。

- 只跑通流程：`kj.pay.channel` 保持 `mock`，不需要任何支付配置
- 接真实支付宝：填 `app-id`、`private-key`、`alipay-public-key`，并把 `channel` 改成 `alipay`

### 4. 启动后端

```bash
cd server
mvn spring-boot:run
```

默认端口 `8080`，接口文档 <http://127.0.0.1:8080/swagger-ui.html>。

### 5. 启动前端

```bash
cd web-c && npm install && npm run dev      # http://127.0.0.1:5173
cd web-mis && npm install && npm run dev    # http://127.0.0.1:5174
```

两个前端没有 mock 开关，必须先起后端（`vite.config.js` 已把 `/api`、`/files` 代理到 `127.0.0.1:8080`）。

---

## 测试

```bash
cd server
mvn test
```

JUnit 5 和 Mockito 覆盖下单幂等、支付、预约、退款、超时退券与限流降级。CI 启动 MySQL 和 Redis，运行真实组件测试，验证库存扣减、并发取消、支付与关单状态竞争、关单租约到期重领。

### 可靠性设计

- **预约库存**。取消和改约根据原预约状态与原号源做条件更新，只有更新成功的事务才写库存。Redis 缓存显示售罄时仍以 MySQL 条件更新为准，故障恢复后保留的旧值不会误拒有位的预约。这也意味着真正售罄时请求仍会访问数据库。
- **支付与关单**。两条路径都竞争 `待支付 / 未收款` 的订单状态。关单与退券同事务提交。关单先完成而渠道已收款时，异步通知写入支付流水和待处理的对账差异，订单保持关闭。
- **任务恢复与监控**。Redis 领取租约为 60 秒，处理后按租约确认，过期的消费者不能确认新的领取。MySQL 默认每 5 分钟尝试扫描至多 200 笔订单。Micrometer 指标 `kj.order.timeout` 按 `source` 和 `outcome` 统计关单结果。
- **限流降级**。Redis 无法提供有效判定时，改用每实例最多 4,096 个活跃桶的固定窗口限流。在 Redis 故障期间，各实例独立计数，整体额度随实例数变化。

集成测试连 `kangjian_cloud_test` 库，可用 `TEST_DB_URL` / `TEST_DB_USER` / `TEST_DB_PASSWORD` / `TEST_REDIS_DB` 指向别处；**没有可用数据库时会自动跳过**，所以 CI 里必须把 `TEST_DB_URL` 指到服务容器。`.github/workflows/ci.yml` 已配好 MySQL 8 + Redis 7，每次 push 跑 `mvn verify` 并构建两个前端。

---

## 压测

单测验证的是"代码逻辑对"，压测验证的是"并发下真的只卖出去 N 个号"。

```bash
node scripts/loadtest/oversell_api.mjs prepare   # 建订单
# 把订单置为已支付（压测只关心约号这一段）
node scripts/loadtest/oversell_api.mjs attack    # 同一时刻并发约号
python scripts/loadtest/loadtest_oversell.py     # 组件级：MySQL 条件更新 / Redis Lua 预扣
```

**接口级实测结果**（本机单实例，`pms_schedule` capacity = 10）：

| 并发请求 | 成功约号 | 「已约满」 | 500 / 非 200 | 耗时 | P95 |
|---:|---:|---:|---:|---:|---:|
| 20 | **10** | 10 | **0** | 60 ms | 56.8 ms |

事后核验：`booked = 10 = capacity`（未超卖）、`app_appointment` 恰好 10 条、
订单 10 张「已预约」+ 10 张仍「已支付待约号」、Redis 预扣余量为 0。

> 接口限流是 5 次/分钟/用户，压测时用多用户分摊以避开限流；否则测到的是限流而不是超卖。
> 完整环境、判定依据与复现步骤见 [`docs/压测报告-号源并发.md`](docs/压测报告-号源并发.md)。

---

## 部署

```bash
cd deploy
cp .env.example .env      # 填 MYSQL_ROOT_PASSWORD、JWT_SECRET、PUBLIC_URL
docker compose up -d --build
docker compose ps         # mysql / redis / server / web 四个服务应为 Up (healthy)
```

客户端 `http://服务器IP/`，管理端 `http://服务器IP:8081/`。上线域名时前面套 nginx 或 Caddy 做 TLS，并把 `.env` 的 `PUBLIC_URL` 改成 `https://域名`。

`V4` 写入的号源是「迁移执行当天往后 7 天」，部署一段时间后预约页会没有可选日期，用脚本滚动补齐（幂等）：

```bash
docker compose exec -T mysql \
  mysql -uroot -p"$MYSQL_ROOT_PASSWORD" kangjian_cloud < demo-refresh-schedules.sql
```

从旧版本升级：若改过已执行过的迁移脚本，Flyway 会报 `Migration checksum mismatch`。库不需要重建，跑一次 `mvn flyway:repair` 只改 `flyway_schema_history` 里的校验和，不动业务数据。

---

## 接口约定

- 返回体 `{ "code": 200, "msg": "success", "data": {} }`，分页 `data` 为 `{ total, list }`
- 错误码 `200` 成功 / `400` 参数错误 / `401` 未登录 / `403` 无权限 / `404` 不存在 / `429` 限流 / `500` 服务异常
- 认证头 `Authorization: Bearer <token>`
- 路径前缀：客户端 `/api/c/**`，管理端 `/api/admin/**`

---

## 已知限制

- 支付默认跑 `mock` 渠道，演示环境不会真实扣款；接支付宝沙箱需自备密钥，回调地址必须公网可达
- **没有真实检验数据源**，不接 LIS / 检验设备，检查结果由医生手工录入；按参考范围随机造数的 `ReportValueFactory` 已停用并保留为反例
- 报告只出 xlsx，PDF 原件上传 / 下载已下线（`app_report` 的 `file_path` 等列是遗留列，代码不读不写）
- 权限只到「域 + 读/写」两级，没有字段级或数据范围；角色没有独立管理页，加角色要走 SQL
- **新建员工时请求体里的密码不生效**，后端统一用默认初始密码，员工首次登录后自行修改
- 报告录入的并发保护是「拒绝」不是「合并」：两位医生同时保存，后提交者整单失败并提示重新录入
- 固定窗口在交界处仍允许短时突发。Redis 恢复后重新使用 Redis 计数，本地额度不合并
- 关单后到账的付款进入管理端对账差异，退款仍需人工处理。部署支付状态改动时先停止旧版实例，再由 Flyway 执行迁移并启动新版
- 操作日志只进库，没有归档与清理任务，长期运行需按 `create_time` 定期归档
- 健康检查只覆盖 MySQL 与 Redis，SMTP、支付宝可达性不参与判定

---

## License

MIT
