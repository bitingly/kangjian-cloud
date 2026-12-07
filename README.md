# 康检云 · 健康体检预约平台

[![CI](https://github.com/bitingly/kangjian-cloud/actions/workflows/ci.yml/badge.svg)](https://github.com/bitingly/kangjian-cloud/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-green)
![MyBatis-Plus](https://img.shields.io/badge/MyBatis--Plus-3.5.9-blue)
![MySQL](https://img.shields.io/badge/MySQL-8-4479A1)
![Redis](https://img.shields.io/badge/Redis-7-DC382D)
![Vue](https://img.shields.io/badge/Vue-3-42b883)

面向体检机构的预约与订单管理平台。客户在线浏览套餐、加购下单、支付、选门店与日期约号、到店出示签到码、体检完成后查看并下载报告；员工在管理端维护套餐、门店、排班、优惠券与客户，前台用签到码核销并生成排队号，叫号检查完成后归档报告。

> 演示项目，数据均为虚构，不涉及真实医疗数据。

---

## 亮点速览

- **号源不超卖** — 扣减是一条带条件的 `UPDATE`，判断和写入在同一条语句内完成；200 线程并发实测，容量 100 卖出 100，不多不少。
- **下单不重复** — 「客户 + 幂等键」唯一索引兜底，重复提交捕获冲突后回查已有订单返回。
- **关单不靠定时扫** — Redis ZSet 存到期时间，Lua 把「取任务 + 删任务」合成一个原子操作；扫表降级为 5 分钟兜底。
- **退款不占数据库连接** — 渠道 HTTP 调用移出事务，三段状态机，请求号幂等，失败留痕供人工处理。
- **缓存三防都做了** — 空值标记防穿透、TTL 随机抖动防雪崩、Redisson 互斥重建防击穿，Redis 异常时整体降级直查库。

---

## 功能

**客户端（web-c）**

- 套餐：按分类浏览、查看检查组与项目明细
- 交易：购物车、下单、支付（Mock 渠道 / 支付宝沙箱）、取消、退款
- 预约：选择门店、日期、时段；支持改约与取消
- 到店：出示 6 位签到码，由前台核销
- 报告：列表、在线预览、下载
- 账户：注册（邮箱验证码）、登录、个人资料、家庭成员

**管理端（web-mis）**

- 工作台：今日订单、待办事项、趋势图
- 业务域管理：套餐、分类、门店、排班、优惠券、活动、规则、客户、用户、预约、签到、报告，共 12 个域的统一增删改查
- 履约：签到核销、叫号、开始检查、完成并归档
- 报告：上传 PDF 原件、维护报告状态

---

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.9、Spring Validation |
| 数据 | MySQL 8、Redis 7（StringRedisTemplate + Redisson）、Flyway |
| 安全 | JWT、自定义拦截器、BCrypt、Redis 登录失败计数与 IP 限流 |
| 支付 | 支付宝沙箱（电脑网站支付）+ Mock 渠道 |
| 前端 | Vue 3、Element Plus、ECharts、Vite、Axios |
| 文档 | SpringDoc OpenAPI 3（Swagger UI） |

---

## 目录结构

```
kangjian-cloud/
├── server/     后端：Spring Boot 3.5 + MyBatis-Plus + MySQL + Redis（191 个类，约 1.2 万行）
├── web-c/      客户端：Vue 3 + Element Plus（14 个页面）
├── web-mis/    管理端：Vue 3 + Element Plus + ECharts（18 个页面）
└── deploy/     Docker Compose 编排与部署脚本
```

后端按业务域分包，每个域自带 `controller / service / mapper / entity / dto / vo`：

```
com.kangjian.cloud
├── common/        统一返回体、业务异常、全局异常处理、掩码工具
├── config/        Web 配置、MyBatis-Plus、Jackson、支付与邮件属性
├── security/      JWT 签发解析、鉴权拦截器、当前用户上下文
├── auth/          登录注册、邮箱验证码、登录失败锁定
├── customer/      客户档案与地址
├── product/       分类、套餐、门店、排班、优惠券
├── cart/          购物车
├── order/         下单、取消、查询、超时关单（延迟队列 + 扫表兜底）
├── payment/       渠道抽象、支付单、退款执行
├── appointment/   预约、改约、取消、重复校验
├── checkin/       签到核销与排队号
├── report/        报告生成、上传、查询
├── exam/          体检记录
└── admin/         管理端框架、运营操作、统计
```

---

## 核心设计

**支付渠道抽象**

业务只依赖 `PaymentChannel` 接口，支付宝与 Mock 各是一个实现，按 bean 名注入到 `Map<String, PaymentChannel>`，切换渠道只改配置：

```
PaymentChannel (interface)
├── AlipayPaymentChannel   @Component("alipay")   电脑网站支付
└── MockPaymentChannel     @Component("mock")     本地联调，直接按成功处理
```

同步回跳、异步通知、主动查单三个入口最终都调用同一个入账方法，入账前做金额合法性、渠道实收、订单应付三层校验。

**订单幂等**

下单时按「客户 + 幂等键」写入，配合数据库唯一索引兜底。重复提交时第二次插入直接冲突，捕获后回查已存在的订单返回，不会产生两笔。

**号源防超卖**

扣减号源是一条带条件的更新语句：

```sql
UPDATE pms_schedule SET booked = booked + #{count}
WHERE id = #{id} AND status = 1 AND booked + #{count} <= capacity
```

判断与写入在同一条 SQL 中完成，靠行锁保证并发下不会超卖；影响行数为 0 即视为号源不足。

这条结论不是推理出来的，是跑出来的。`ScheduleConcurrencyTest` 在真实 MySQL 上开 200 个线程同时抢同一个容量 100 的号源：

```
[EVIDENCE] 号源扣减 线程=200 容量=100 成功=100 失败=100 落库booked=100
[EVIDENCE] 并发还号 尝试=40 成功=10 落库booked=0
[EVIDENCE] 订单状态CAS 并发请求=50 抢到状态1->2的=1
```

换成「先 SELECT 判余量、再 UPDATE 扣减」的写法，判断与写入之间会出现窗口，同一批并发线程里就会有多个请求读到同一个「还剩 1 个」然后各扣一次——这正是本类要卡住的东西。

**签到与排队**

核销支持 6 位签到码、完整预约单号、当日排队号三种输入。签到记录先加行锁再判状态，防止两个窗口同时核销；排队号取当日最大值加一，由唯一索引 `(store_id, checkin_date, queue_no)` 兜底，冲突时重试。

**超时关单**

下单时把到期时间写入 Redis ZSet（`kj:order:delay`，member 为订单号、score 为到期毫秒时间戳），后台每 10 秒取一次到期订单。取任务用一段 Lua 把 `ZRANGEBYSCORE` 与 `ZREM` 合成原子操作——分两步做的话，两个实例可能拿到同一批订单、重复关单。

扫表保留为兜底，间隔从 60 秒放宽到 5 分钟，覆盖 Redis 宕机期间下的单、入队失败的单、队列数据被误删的单。两条路共用一个 `closeOne(orderNo)`，关单 SQL 带 `status = 待支付 AND pay_status = 未支付` 条件：用户刚好付款成功时更新 0 行，自动跳过，不会出现「钱收了单没了」。

**退款三段事务**

1. 事务内：`for update` 锁定订单，落退款单，状态置「处理中」
2. 事务外：调用支付渠道退款，避免第三方 HTTP 调用占用数据库连接
3. 事务内：更新退款单与订单状态，归还号源与优惠券

渠道调用失败时用独立小事务把退款单置为失败，保留记录供人工处理。

**管理端模板方法**

12 个业务域的增删改查收敛到一个 Controller，每个域实现一个 `AdminCrudHandler`，只描述自己的差异（表、字段、关键字列、状态码、DTO 转换），流程由抽象类固定：

```
AdminCrudController  /api/admin/{domain}
        │
        ▼
AdminCrudRegistry    启动时按 domain 建立索引，重复或空注册直接启动失败
        │
        ▼
AdminCrudHandler     分页 / 详情 / 新增 / 修改 / 删除 五个动作 + 八个钩子
```

新增业务域只需写一个 Handler，不改 Controller。修改采用「先读库、再按 DTO 覆盖」的方式，未传字段保持原值。

**缓存**

套餐详情走 Redis 缓存（手写 read-through，没用 `@Cacheable`，因为注解做不了「基础 TTL + 每 key 随机抖动」）：空值标记防穿透、TTL 随机抖动防雪崩、Redisson `RLock` 互斥重建防击穿。锁显式指定 5 秒租期、关闭看门狗——重建是毫秒级任务，要的是进程被 kill 后锁能自动消失，而不是无限续期；释放前先判 `isHeldByCurrentThread()`，避免租期已过时 unlock 抛异常。Redis 任意一步异常都只打 warn 并降级为直查数据库，接口不挂。

**数据库版本化**

Flyway 管理全部 DDL，当前 V1 → V20。空库启动自动建表并灌入演示数据，不需要手动执行 SQL。

迁移脚本里**不写 `CREATE DATABASE` / `USE`**：建库交给运行环境，Flyway 只往「当前连接的库」里建表。早期版本在 V1 里写死了 `USE kangjian_cloud`，导致连到任何别名的库（测试库、改过库名的部署）时表会被悄悄建到 `kangjian_cloud`，本库一张表都没有、V2 的 seed 随即报「表不存在」。这个问题已经修掉；从旧版本升级的开发机需要执行一次 `flyway repair`（见下方「从旧版本升级」）。

---

## 快速开始

### 1. 准备环境

- JDK 17
- MySQL 8
- Redis
- Node.js 18+

### 2. 建库

```sql
CREATE DATABASE kangjian_cloud DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_general_ci;
```

不需要手动建表：启动时 Flyway 会执行 `server/src/main/resources/db/migration` 下的 18 个脚本，其中 `V2`、`V4`、`V11` 写入演示数据（分类、套餐、门店、未来 7 天号源、优惠券、检查组）。管理端管理员账号在空库首次启动时由 `AdminAccountInitializer` 用 BCrypt 生成。

### 3. 配置

```bash
cd server/src/main/resources
cp application-local.yml.example application-local.yml
```

`application-local.yml` 放本地密钥，已在 `.gitignore` 中。

- 只跑通流程：`kj.pay.channel` 保持 `mock`，不需要任何支付配置
- 接真实支付宝：填 `app-id`、`private-key`、`alipay-public-key`，并把 `channel` 改成 `alipay`

数据库与 Redis 连接可用环境变量覆盖（`DB_URL` / `DB_USER` / `DB_PASSWORD` / `REDIS_HOST`）。

### 4. 启动后端

```bash
cd server
mvn spring-boot:run
```

默认端口 `8080`，接口文档：http://127.0.0.1:8080/swagger-ui.html

### 5. 启动前端

```bash
# 客户端
cd web-c
npm install
npm run dev        # http://127.0.0.1:5173

# 管理端
cd web-mis
npm install
npm run dev        # http://127.0.0.1:5174
```

两个前端没有 mock 开关，启动前必须先把后端跑起来（`vite.config.js` 已把 `/api`、`/files` 代理到 `127.0.0.1:8080`）。

---

## 测试

```bash
cd server
mvn test          # 单元测试 + 并发集成测试
```

| 类别 | 数量 | 说明 |
|---|---|---|
| 单元测试 | 66 | 纯 Mockito 不启 Spring，毫秒级；覆盖下单、支付、预约、退款、套餐结构、报告生成、统计聚合 |
| 并发集成测试 | 3 | 跑在真实 MySQL 上，验证号源不超卖、还号不减成负数、订单状态 CAS 只有一个赢家 |

并发集成测试连的是 `kangjian_cloud_test` 库（不是开发库），需要本机有 MySQL 与 Redis。用环境变量可以指到别处：

```bash
TEST_DB_URL='jdbc:mysql://localhost:3306/kangjian_cloud_test?...' \
TEST_DB_USER=root TEST_DB_PASSWORD=1234 TEST_REDIS_DB=15 mvn test
```

**没有可用数据库时该测试类会自动跳过**，不会让构建变红——也正因如此，CI 里必须把 `TEST_DB_URL` 指到服务容器，否则它会静默跳过、等于没测。`.github/workflows/ci.yml` 已经配好 MySQL 8 + Redis 7 服务容器：每次 push 跑 `mvn verify`，同时把两个前端各构建一次。

---

## 部署

`deploy/` 下是一套 Docker Compose 配置：

```
mysql   8.0     数据卷持久化
redis   7       AOF 持久化
server  Spring Boot 多阶段构建（Maven 打包 → JRE 运行）
web     nginx，80 端口客户端、8081 端口管理端
```

```bash
cd deploy
cp .env.example .env      # 填 MYSQL_ROOT_PASSWORD、JWT_SECRET、PUBLIC_URL
docker compose up -d --build
```

验证：

```bash
docker compose ps                                  # 四个服务都应为 Up (healthy)
docker compose logs -f server | head -50
```

看到 `[MIS] 空库初始化完成` 说明库已建好。客户端 `http://服务器IP/`，管理端 `http://服务器IP:8081/`。

`V4` 写入的号源是「迁移执行当天往后 7 天」，部署一段时间后预约页会没有可选日期，用脚本滚动补齐（幂等）：

```bash
docker compose exec -T mysql \
  mysql -uroot -p"$MYSQL_ROOT_PASSWORD" kangjian_cloud < demo-refresh-schedules.sql
```

上线域名时在前面套一层 nginx 或 Caddy 做 TLS，反代到 80 与 8081，同时把 `.env` 的 `PUBLIC_URL` 改成 `https://域名`。

### 从旧版本升级

`V1__init.sql` 里删掉了写死的 `CREATE DATABASE` / `USE kangjian_cloud`（原因见上文「数据库版本化」），改了已执行过的迁移，Flyway 会报校验和不匹配：

```
Validate failed: Migration checksum mismatch for migration version 1
```

已有的库不需要重建，修一次校验和即可（只改 `flyway_schema_history` 里的记录，不动业务数据）：

```bash
cd server
FLYWAY_URL='jdbc:mysql://127.0.0.1:3306/kangjian_cloud?useSSL=false&allowPublicKeyRetrieval=true' \
FLYWAY_USER=root FLYWAY_PASSWORD=你的密码 \
FLYWAY_LOCATIONS=filesystem:src/main/resources/db/migration \
mvn org.flywaydb:flyway-maven-plugin:11.7.2:repair
```

全新部署（空库）不受影响。

---

## 接口约定

统一返回体：

```json
{ "code": 200, "msg": "success", "data": {} }
```

分页：

```json
{ "code": 200, "data": { "total": 42, "list": [] } }
```

错误码：`200` 成功 / `400` 参数错误 / `401` 未登录 / `403` 无权限 / `404` 不存在 / `500` 服务异常。

认证请求头：`Authorization: Bearer <token>`

路径前缀：客户端 `/api/c/**`，管理端 `/api/admin/**`

---

## 已知限制

- 支付默认跑 `mock` 渠道，演示环境不会真实扣款；接支付宝沙箱需要自备密钥，回调地址必须公网可达
- 报告以管理端上传的 PDF 原件为准，不接 LIS / 检验设备，没有真实检验数据
- 管理端只有角色字段区分（管理员 / 普通用户），未实现接口级 RBAC 权限校验
- 管理端修改套餐结构时，会为该套餐整体重建专属检查组，不做增量 diff
- **没做过压测**：并发测试验证的是「不出错」（不超卖、不重复），不是吞吐量，没有 QPS / P99 这类性能数据
- 集成测试只有并发相关的 3 个用例，下单 / 支付 / 退款链路仍靠单测 + 手工回归

---

## License

MIT
