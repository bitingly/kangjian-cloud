# 康检云 · 后端服务

美年大健康体检平台的后端，基于 Spring Boot 3 + MyBatis-Plus + MySQL + Redis。

## 技术栈

| 组件 | 版本 | 用途 |
|---|---|---|
| JDK | 17 | — |
| Spring Boot | 3.5.16 | Web 框架 |
| MyBatis-Plus | 3.5.9 | ORM（单表 CRUD、分页、逻辑删除） |
| MySQL | 8.0.24 | 主数据库（40 张表） |
| Flyway | — | 数据库版本管理（V1~V7 迁移脚本） |
| Redis | 5.0.14 | 验证码、限频、登录防爆破 |
| JJWT | 0.12.6 | JWT 签发与校验（HS384） |
| spring-security-crypto | — | BCrypt 密码加密 |
| spring-boot-starter-mail | — | 邮箱验证码 |
| springdoc-openapi | 2.8.9 | 接口文档（Swagger UI） |

## 快速开始

### 前置依赖

```bash
# 1. MySQL 8.0(端口 3306),建库 kangjian_cloud
#    首次启动时 Flyway 会自动建 40 张表并灌入种子数据

# 2. Redis(端口 6379)
cd "F:\java code\redis"
.\redis-server.exe
```

### 启动

```bash
mvn spring-boot:run
# 默认端口 8080,profile = dev
```

### 环境变量(生产必配)

| 变量 | 说明 | 本地默认 |
|---|---|---|
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | 数据库连接 | localhost / root / 1234 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Redis 连接 | 127.0.0.1 / 6379 / 空 |
| `JWT_SECRET` | JWT 签名密钥(**必须覆盖**) | 开发用占位值 |
| `SMTP_USER` / `SMTP_PASS` | 发信邮箱 + 授权码 | 空(不真发邮件) |
| `SPRING_PROFILES_ACTIVE` | `dev` / `prod` | dev |

### 配置分环境

```
application.yml        公共配置(只有开发默认值,不含真实密钥)
application-dev.yml    debug 日志、打印 SQL、允许回显验证码
application-prod.yml   info 日志、关闭 SQL 打印、关闭 Swagger、禁止回显
```

## 接口文档

启动后访问：`http://localhost:8080/swagger-ui.html`

## 已实现接口

### C 端(用户端)

| 方法 | 路径 | 说明 | 鉴权 |
|---|---|---|---|
| GET | `/api/c/ping` | 健康检查 | 免 |
| GET | `/api/c/categories` | 套餐分类 | 免 |
| GET | `/api/c/packages` | 套餐列表（分页/关键词/排序） | 免 |
| GET | `/api/c/packages/{id}` | 套餐详情 | 免 |
| GET | `/api/c/stores` | 门店列表 | 免 |
| POST | `/api/c/auth/sms` | 发送邮箱验证码 | 免 |
| POST | `/api/c/auth/register` | 注册（邮箱+验证码+密码，注册即登录） | 免 |
| POST | `/api/c/auth/login` | 登录（邮箱/用户名 + 密码） | 免 |

### MIS 端(管理端)

| 方法 | 路径 | 说明 | 鉴权 |
|---|---|---|---|
| POST | `/api/admin/auth/login` | 管理员登录 | 免 |

## 安全设计

- **密码**：BCrypt（自带随机盐 + 慢哈希），数据库中不存在明文
- **JWT**：HS384、24 小时过期，载荷只放 userId / username / role（**不放任何秘密**）
- **验证码**：Redis 存储，5 分钟过期、60 秒限频、一次性、错 5 次作废
  - ★ 校验用 **Lua 脚本**保证"取码-计数-比对-删除"原子执行，杜绝并发重放
- **防账号枚举**：账号不存在与密码错误返回**同一句话**
- **防爆破**：账号连续失败 5 次锁 10 分钟 + 同 IP 每分钟最多 20 次登录
- **越权防护（IDOR）**：所有"我的数据"查询都带 `customer_id = UserContext.getUserId()`
- **ThreadLocal**：请求结束 `clear()`，避免线程池复用导致用户数据串号
- **异常**：兜底异常只返回"服务器开小差了"，完整堆栈只进日志

## 目录结构

```
com.kangjian.cloud
├── common/         统一返回 R / RPage / RCode、BaseEntity、BizException、全局异常
├── config/         MyBatisPlus、OpenAPI、WebMvc(拦截器与放行清单)、PasswordEncoder Bean、时间自动填充
├── security/       JwtUtil、UserContext(ThreadLocal)、AuthInterceptor
├── product/        套餐 / 分类 / 门店（Entity + Mapper + Service + VO + Controller）
├── customer/       客户实体与 Mapper
├── system/         管理员 sys_user（Entity + Mapper）
└── auth/           认证模块
    ├── dto/        SendCodeDTO / RegisterDTO / LoginDTO
    ├── vo/         LoginVO
    ├── service/    SmsCodeService(Redis+Lua) / AuthService / LoginAttemptService
    └── controller/ CAuthController / AdminAuthController
```

## 数据库迁移

```
src/main/resources/db/migration/
├── V1__init.sql                      40 张表
├── V2__seed.sql                      套餐/分类/门店/号源等种子数据
├── V3__cart_store_nullable.sql
├── V4__seed_demo.sql
├── V5__appointment_order_nullable.sql
├── V6__order_pay_channel.sql
└── V7__customer_phone_nullable.sql   邮箱注册后 phone 允许为空
```

## 学习文档

- [`docs/登录系统零基础详解.md`](docs/登录系统零基础详解.md) —— 登录全流程、13 组文件逐行讲解、三条链路、FAQ、自测题
- [`docs/Redis零基础详解.md`](docs/Redis零基础详解.md) —— Redis 入门、命令实战、项目里 6 个 key 的拆解、Lua 原理
- [`docs/登录改造DDL.sql`](docs/登录改造DDL.sql) —— 登录改造的 DDL 存档

## 开发进度

- [x] 工程骨架 / 统一返回 / 全局异常 / 分页
- [x] 套餐、分类、门店查询接口
- [x] 登录模块（注册 / 登录 / MIS 登录 / Redis 验证码 / 防爆破 / 配置分环境）
- [ ] 购物车
- [ ] 订单（事务 / 快照 / 幂等 / 状态机）
- [ ] 支付（回调幂等）
- [ ] 预约 / 签到 / 排队
- [ ] 体检报告
- [ ] MIS 18 个业务域 CRUD
- [ ] 审计日志 / 单元测试 / 部署

## 说明

- 管理端默认账号 `admin` / `123456`，**上线前必须修改**
- 生产环境必须通过环境变量注入密钥，配置文件中不出现真实密码