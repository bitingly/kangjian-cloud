# 康检云 · 健康体检系统

学习演示项目 **数据全为虚构**,不涉及真实医疗数据。

```
kangjian-cloud/
├── kangjian-cloud-server/        # 后端:Spring Boot 3.5.16 + MyBatis-Plus + MySQL 8 + Redis
│   └── src/main/resources/db/migration/V1__init.sql   # 40 张表完整 DDL(Flyway 自动执行)
├── kangjian-cloud-web-c/         # C 端(客户):Vue3 + Element Plus,开发端口 5173
├── kangjian-cloud-web-mis/       # MIS 端(员工):Vue3 + Element Plus + ECharts,开发端口 5174
└── docs/                         # 架构图 / 压测报告 / 演示脚本
```

---

## 一、两个前端怎么跑

```powershell
# C 端(客户)
cd "F:\java code\kangjian-cloud\kangjian-cloud-web-c"
npm install
npm run dev          # → http://127.0.0.1:5173

# MIS 端(员工)
cd "F:\java code\kangjian-cloud\kangjian-cloud-web-mis"
npm install
npm run dev          # → http://127.0.0.1:5174
```

**登录方式(现在是 Mock 模式,不需要后端)**

| 端 | 账号 | 密码 / 验证码 |
|---|---|---|
| C 端 | 任意 11 位手机号 | 验证码固定 **123456** |
| MIS 端 | 任意(默认 admin) | 任意密码(默认 123456) |

> ⚠️ **Mock 模式下 5173 和 5174 各自独立**,两端的购物车/订单不互通。
> 这是正常的:接上真实后端后,两端共用同一个 MySQL。

---

## 二、Mock ↔ 真实后端的切换开关

**每个前端只有一个地方要改**:

```js
// kangjian-cloud-web-c/src/utils/request.js
// kangjian-cloud-web-mis/src/utils/request.js
export const USE_MOCK = true      // ← 改成 false 就走真实后端
```

| USE_MOCK | 行为 |
|---|---|
| `true`(默认) | 走 `src/mock/`,不需要后端,页面所有交互都能点 |
| `false` | 走 `axios` → `/api/**` → Vite 代理到 `http://127.0.0.1:8080` |

---

## 三、后端约定(照着写 Controller 就行)

### 3.1 统一返回

```json
{ "code": 200, "msg": "success", "data": { } }
```

前端 `request.js` 已经把外壳拆掉了,页面直接拿 `data`。
错误码约定:`200` 成功 / `400` 参数错误 / `401` 未登录 / `403` 无权限 / `404` 不存在 / `500` 服务异常。

### 3.2 分页返回

```json
{ "code": 200, "data": { "total": 42, "list": [ ] } }
```

### 3.3 认证

- 请求头:`Authorization: Bearer <token>`
- C 端 token 存 `localStorage.kj_c_token`,MIS 端存 `localStorage.kj_m_token`(**双端 token 隔离**)

---

## 四、C 端页面 ↔ 后端接口对照表

| 页面 | 路由文件 | 后端接口 |
|---|---|---|
| 登录 | `views/Login.vue` | `POST /api/c/auth/sms`、`POST /api/c/auth/login` |
| 首页 | `views/Home.vue` | `GET /api/c/packages` |
| 套餐列表 | `views/PackageList.vue` | `GET /api/c/packages?category&keyword&sortBy`、`GET /api/c/categories` |
| 套餐详情 | `views/PackageDetail.vue` | `GET /api/c/packages/{id}`(返回 groups/items 三层) |
| 购物车 | `views/Cart.vue` | `GET /api/c/cart`、`PUT /api/c/cart/{id}`、`DELETE /api/c/cart/{id}` |
| 确认订单 | `views/Checkout.vue` | `GET /api/c/stores`、`GET /api/c/schedules`、`GET /api/c/coupons`、`POST /api/c/orders` |
| 模拟支付 | `views/Pay.vue` | `GET /api/c/orders/{orderNo}`、`POST /api/c/pay/{orderNo}` |
| 订单列表 | `views/OrderList.vue` | `GET /api/c/orders?status`、`POST /api/c/appointments` |
| 订单详情 | `views/OrderDetail.vue` | `GET /api/c/orders/{orderNo}` |
| 我的预约 | `views/AppointmentList.vue` | `GET /api/c/appointments` |
| 预约详情 | `views/AppointmentDetail.vue` | `GET /api/c/appointments/{id}`(+ 改约/取消) |
| 我的报告 | `views/ReportList.vue` | `GET /api/c/reports`、`GET /api/c/reports/{id}/download` |
| 报告详情 | `views/ReportDetail.vue` | `GET /api/c/reports/{id}` |
| 个人中心 | `views/Profile.vue` | `GET /api/c/profile`、`PUT /api/c/profile` |
| 家庭成员 | `views/Family.vue` | `GET/POST /api/c/family`、`DELETE /api/c/family/{id}` |

## 五、MIS 端页面 ↔ 后端接口对照表

### 5.1 通用 CRUD(20 张表共用一套)

前端 `src/api/crud.js` 用 `domain` 参数区分业务域:

```
GET    /api/admin/{domain}?page&size&keyword&status   → { total, list }
GET    /api/admin/{domain}/{id}
POST   /api/admin/{domain}
PUT    /api/admin/{domain}/{id}
DELETE /api/admin/{domain}/{id}
```

| domain | 对应页面 | 对应表 |
|---|---|---|
| `package` | 套餐管理 | `pms_package` |
| `category` | 分类管理 | `pms_category` |
| `store` | 门店管理 | `pms_store` |
| `schedule` | 排期管理 | `pms_schedule` |
| `appointment` | 预约管理 | `app_appointment` |
| `checkin` | 签到接待 | `app_checkin` |
| `report` | 报告中心 | `app_report` |
| `customer` | 客户档案 | `cus_customer` |
| `coupon` | 优惠券 | `mkt_coupon` |
| `activity` | 活动管理 | `mkt_activity` |
| `rule` | 定价规则 | `mkt_rule` |
| `user` | 员工管理 | `sys_user` |
| `role` | 角色管理 | `sys_role` |
| `menu` | 菜单管理 | `sys_menu` |
| `dict` | 字典管理 | `sys_dict_type` |
| `dept` | 部门管理 | `sys_dept` |
| `log` | 操作日志(只读) | `sys_oper_log` |
| `audit` | 审计日志(只读) | `sys_audit_log` |

### 5.2 特殊接口

| 页面 | 接口 |
|---|---|
| 登录 | `POST /api/admin/auth/login` |
| 工作台 | `GET /api/admin/dashboard` |
| 数据看板 | `GET /api/admin/stats/overview`、`GET /api/admin/stats/detail` |
| 叫号大屏 | `GET /api/admin/queue`、`POST /api/admin/queue/call`、`POST /api/admin/queue/finish` |
| 医生工作站 | `GET /api/admin/exam/current`、`PUT /api/admin/exam/current` |
| 签到核销 | `POST /api/admin/checkin`(`{ checkinCode }`,成功返回 `queueNo`) |
| 报告重试 | `POST /api/admin/report/{id}/retry` |

---

## 六、当前完成度

| 部分 | 状态 |
|---|---|
| 40 张表 DDL | ✅ `src/main/resources/db/migration/V1__init.sql` |
| C 端 15 个页面 | ✅ 全部完成,`npm run build` 通过 |
| MIS 端 25 个页面 | ✅ 全部完成 |
| Mock 数据 + 通用 CRUD | ✅ 两端都能脱离后端完整演示 |
| 后端 Spring Boot 工程 | ⏳ 待建 |

## 七、开发提示

1. **改前端只需要看 `src/api/*.js`** —— 接口路径都在那里,和后端对齐即可
2. **Mock 逻辑在 `src/mock/index.js`** —— 每加一个后端接口,先在那里加一条对应规则,前端可以先行开发
3. **两端共用同一个后端** —— C 端前缀 `/api/c/**`,MIS 端前缀 `/api/admin/**`
4. 报告文件走 `/files/**`(Nginx/Vite 都已配代理)
