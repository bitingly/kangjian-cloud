# 康检云 · 健康体检预约平台

![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-green)
![MyBatis-Plus](https://img.shields.io/badge/MyBatis--Plus-3.5.9-blue)
![MySQL](https://img.shields.io/badge/MySQL-8-4479A1)
![Redis](https://img.shields.io/badge/Redis-7-DC382D)
![Vue](https://img.shields.io/badge/Vue-3-42b883)

一个面向体检机构的预约与订单管理平台：客户在线浏览套餐、下单支付、预约到店、到店出示签到码、查看并下载报告；员工在管理端维护套餐、排班、客户与订单，前台用签到码核销，叫号完成后体检报告自动生成。

> 演示项目，所有数据均为虚构，不涉及真实医疗数据。

---

## 目录结构

```
kangjian-cloud/
├── server/     后端：Spring Boot 3.5 + MyBatis-Plus + MySQL + Redis（168 个类 / ~9K 行）
├── web-c/      客户端：Vue 3 + Element Plus（15 个页面）
└── web-mis/    管理端：Vue 3 + Element Plus + ECharts（25 个页面）
```

---

## 核心设计

**支付渠道抽象**

支付入口只依赖 `PaymentChannel` 接口，支付宝沙箱和 Mock 渠道各是一个实现类，靠配置切换，业务代码不需要知道当前走哪个渠道。

```
PaymentChannel (interface)
├── AlipayPaymentChannel   @Component("alipay")   电脑网站支付
└── MockPaymentChannel     @Component("mock")     本地联调，直接按成功处理
```

**订单幂等**

下单时写入按客户维度生成的幂等键，配合数据库唯一索引兜底。用户重复点击或客户端重试时，第二次插入直接冲突，捕获后返回已存在的订单，不会产生两笔。

**预约防重**

`AppointmentDuplicateChecker` 在创建预约前校验同一客户、同一门店、同一时段是否已有有效预约，避免重复占号。

**认证与限流**

JWT 无状态认证，C 端与管理端 token 隔离（不同存储 key、不同拦截路径）。登录失败次数存 Redis，连续 5 次错误锁定 10 分钟。

**数据库版本化**

Flyway 管理全部 DDL，当前 V1 → V16。空库启动会自动建表并灌入种子数据，不需要手动执行 SQL。

---

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.9、Spring Validation |
| 数据 | MySQL 8、Redis、Flyway |
| 安全 | JWT、自定义拦截器、Redis 登录失败计数 |
| 支付 | 支付宝沙箱（电脑网站支付）+ Mock 渠道 |
| 前端 | Vue 3、Element Plus、ECharts、Vite、Axios |
| 文档 | SpringDoc OpenAPI 3（Swagger UI） |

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

不需要手动建表，启动时 Flyway 会自动执行 `server/src/main/resources/db/migration` 下的 17 个脚本，其中 `V2`、`V4`、`V11` 会写入演示数据（4 个分类、6 个套餐、2 家门店、未来 7 天号源、优惠券、检查组）。管理端管理员账号在空库首次启动时由 `AdminAccountInitializer` 用 BCrypt 生成。

### 3. 配置

```bash
cd server/src/main/resources
cp application-local.yml.example application-local.yml
```

`application-local.yml` 用来放本地密钥，已在 `.gitignore` 中，不会提交。

- 只想跑通流程：`kj.pay.channel` 保持 `mock`，不需要任何支付配置
- 想接真实支付宝：填 `app-id`、`private-key`、`alipay-public-key`，并把 `channel` 改成 `alipay`

数据库和 Redis 连接可以通过环境变量覆盖（`DB_URL` / `DB_USER` / `DB_PASSWORD` / `REDIS_HOST`），也可以直接改 `application.yml`。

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

两个前端的所有请求都走后端接口，没有 mock 开关，启动前必须先把后端跑起来（`vite.config.js` 里已把 `/api`、`/files` 代理到 `127.0.0.1:8080`）。

---

## 部署上线

`deploy/` 下是一套 Docker Compose 配置，一台装了 Docker 的 Linux 机器上一条命令就能起：

```text
docker compose 编排
├── mysql   8.0        数据卷持久化
├── redis   7          AOF 持久化
├── server  Spring Boot 多阶段构建（Maven 打包 -> JRE 运行）
└── web     nginx，80 端口客户端、8081 端口管理端
```

### 1. 准备

- 一台 2C4G 以上的 Linux 服务器，装好 Docker 和 Docker Compose 插件
- 安全组/防火墙放行 80 和 8081

### 2. 拉代码、写配置

```bash
git clone <仓库地址> kangjian-cloud
cd kangjian-cloud/deploy
cp .env.example .env
```

编辑 `.env`，三个值都要改：

```bash
# 数据库 root 密码，自己定
MYSQL_ROOT_PASSWORD=换成强密码

# JWT 签名密钥，至少 32 位。生成一个：
openssl rand -base64 32
JWT_SECRET=把上面命令的输出粘贴进来

# 对外访问地址，支付完成跳回用；换域名时同步改这里
PUBLIC_URL=http://你的服务器IP
```

> **数据库名不要改。** `V1__init.sql` 里写死了 `CREATE DATABASE kangjian_cloud` 和 `USE kangjian_cloud`，
> 换成别的库名会让后续迁移找不到表。Compose 里已经固定成 `kangjian_cloud`，保持默认即可。

### 3. 启动

```bash
cd deploy
docker compose up -d --build
```

首次构建要拉 Maven 依赖和 npm 包，5~15 分钟。之后改代码重建只需增量。

镜像构建时 `Dockerfile.server` 会通过 `deploy/maven-settings.xml` 走阿里云 Maven 镜像，`Dockerfile.web` 用 `npmmirror`，网络不会卡住。

### 4. 验证

```bash
docker compose ps            # 四个服务都应该是 Up (healthy)
docker compose logs -f server | head -50
```

看到 `[MIS] 空库初始化完成:管理员账号 admin / 123456` 就说明库建好了。

- 客户端：`http://服务器IP/`
- 管理端：`http://服务器IP:8081/`，账号 `admin / 123456`
- 接口文档在生产 profile 下是关闭的（`application-prod.yml` 里 `springdoc.api-docs.enabled=false`）

### 5. 演示号源过期怎么办

`V4__seed_demo.sql` 写入的号源是“迁移执行当天往后 7 天”，部署一两周后预约页就没有可选日期了。用这个脚本滚动补齐（幂等，重复执行不会覆盖已约数量）：

```bash
docker compose exec -T mysql \
  mysql -uroot -p"$MYSQL_ROOT_PASSWORD" kangjian_cloud < demo-refresh-schedules.sql
```

长期挂演示站的话，可以加一条 cron 每天跑一次。

### 6. 上域名和 HTTPS

前面套一层 nginx 或 Caddy 做 TLS 终止，把 443 反代到本机的 80（客户端）和 8081（管理端），同时把 `.env` 的 `PUBLIC_URL` 改成 `https://你的域名`。容器内部的 nginx 不需要改。

### 常见问题

| 现象 | 原因 |
|---|---|
| `server` 启动后立刻退出，日志里有 `Communications link failure` | MySQL 还没就绪，等 healthcheck 通过；仍失败就看 `docker compose logs mysql` |
| 打开页面白屏、接口 404 | 反代没生效，检查是否访问的是 80/8081 而不是 8080 |
| 登录提示账号密码错误 | 空库才会自动建 admin，已有数据时不会覆盖；确认库是新建的 |
| 支付点了没反应 | 演示环境 `PAY_CHANNEL=mock`，正常应直接跳成功；若报错看 server 日志 |

---

## 登录方式

| 端 | 账号 | 凭据 |
|---|---|---|
| 客户端 · 登录 | 邮箱或用户名 | 密码 |
| 客户端 · 注册 | 用户名 + 邮箱 | 邮箱验证码 + 密码 |
| 管理端 | `admin` | `123456` |

客户端注册时验证码发到邮箱，5 分钟有效。开发环境未配置 SMTP 时验证码直接在接口响应里返回（`kj.email-code.return-mock-code=true`），不会真的发信。

---

## 功能模块

| 模块 | 内容 |
|---|---|
| 认证 | 邮箱验证码注册、邮箱 / 用户名密码登录、管理端密码登录、JWT 签发与校验、登录失败锁定 |
| 客户 | 个人档案、家庭成员、资料修改 |
| 商品 | 套餐（分类 / 分组 / 项目三层结构）、门店、排班、优惠券 |
| 购物车 | 加购、改数量、删除 |
| 订单 | 下单（幂等）、取消、超时自动关闭、退款 |
| 支付 | 支付宝沙箱、Mock 渠道、支付回调、主动查单 |
| 预约 | 创建、改约、取消、重复预约校验 |
| 签到 | 到店签到、叫号、完成 |
| 报告 | 报告列表、详情、下载 |
| 后台 | 通用 CRUD（18 个业务域）、RBAC、字典、操作日志、审计日志 |

---

## 接口约定

统一返回体：

```json
{ "code": 200, "msg": "success", "data": {} }
```

分页返回：

```json
{ "code": 200, "data": { "total": 42, "list": [] } }
```

错误码：`200` 成功 / `400` 参数错误 / `401` 未登录 / `403` 无权限 / `404` 不存在 / `500` 服务异常。

认证请求头：`Authorization: Bearer <token>`

路径前缀：客户端 `/api/c/**`，管理端 `/api/admin/**`

---

## 已知限制

- 支付目前跑 `mock` 渠道，演示环境不会真实扣款；接支付宝需要自己配密钥，且回调地址必须公网可达
- **报告里的检查结果值是按套餐参考范围模拟生成的，不是真实检验数据**：真实项目应接 LIS/检验设备，
  本项目只实现"完成体检 → 落体检记录 → 生成报告 → 客户端查看/下载"的链路
- 管理端改套餐结构时，后端给该套餐生成一套专属检查组（`pms_group.code = PKG{packageId}_G{n}`），
  不会改动公共组；重复保存是整体重建，不做增量 diff
- 工作台图表和今日订单卡片都按订单创建时间统计，与“预约数”不是同一口径
- 未做压测，没有性能数据
- 单元测试 38 个，覆盖下单、支付、预约、退款、套餐结构、报告生成，没有集成测试和 CI

---

## License

MIT
