# 康检云 · 健康体检预约平台

![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-green)
![MyBatis-Plus](https://img.shields.io/badge/MyBatis--Plus-3.5.9-blue)
![MySQL](https://img.shields.io/badge/MySQL-8-4479A1)
![Redis](https://img.shields.io/badge/Redis-7-DC382D)
![Vue](https://img.shields.io/badge/Vue-3-42b883)

一个面向体检机构的预约与订单管理平台：客户在线浏览套餐、下单支付、预约到店、签到叫号、下载报告；员工在管理端维护套餐、排班、客户、订单和报告。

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

不需要手动建表，启动时 Flyway 会自动执行 `server/src/main/resources/db/migration` 下的 16 个脚本。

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

两个前端各有一个 Mock 开关，在 `src/utils/request.js`：

```js
export const USE_MOCK = true   // true 不依赖后端；false 走后端接口
```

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

- 支付宝使用沙箱环境，回调地址需要公网可达（本地联调可用内网穿透，或依赖主动查单）
- 未做压测，没有性能数据
- 单元测试尚未补齐

---

## License

MIT
