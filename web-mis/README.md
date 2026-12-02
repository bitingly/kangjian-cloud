# 康检云 · MIS 管理端

美年大健康体检平台的后台管理前端，基于 Vue 3 + Vite + Element Plus + ECharts。

## 技术栈

| 组件 | 版本 | 说明 |
|---|---|---|
| Vue | 3.5 | 组合式 API |
| Vite | 6.0 | 开发服务器端口 **5174** |
| Element Plus | 2.9 | UI 组件库 |
| **ECharts** | 5.5 | 数据看板图表 |
| Pinia | 2.3 | 状态管理 |
| Axios | 1.7 | HTTP 封装 |

## 快速开始

```bash
npm install
npm run dev          # http://127.0.0.1:5174
npm run build
```

**前置条件**：后端运行在 **8080**（已代理 `/api`、`/files`、`/ws`）。

## 目录结构

```
src/
├── api/          接口定义(admin auth / 各管理域)
├── components/
├── layout/       MisLayout(侧边菜单 + 顶栏)
├── router/       路由 + 管理员登录守卫
├── store/        Pinia
├── utils/        request.js / auth.js
└── views/
    ├── Login.vue        管理员登录
    └── ...
```

## 已实现功能

- [x] **管理员登录**（用户名 + 密码，角色 `admin`）
- [x] 登录守卫（未登录跳转）
- [ ] 数据看板（ECharts）
- [ ] 套餐 / 分类 / 门店管理
- [ ] 订单 / 预约 / 报告管理
- [ ] 18 个业务域的统一 CRUD

## 说明

管理端**不开放自助注册** —— 管理员账号只能由系统或超级管理员创建。
默认账号：`admin` / `123456`（**上线前必须修改**）。