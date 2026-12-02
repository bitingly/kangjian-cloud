# 康检云 · C 端(客户端)

美年大健康体检平台的用户端前端，基于 Vue 3 + Vite + Element Plus。

## 技术栈

| 组件 | 版本 | 说明 |
|---|---|---|
| Vue | 3.5 | 组合式 API（`<script setup>`） |
| Vite | 6.0 | 构建工具，开发服务器端口 **5173** |
| Element Plus | 2.9 | UI 组件库 |
| Pinia | 2.3 | 状态管理（user / cart） |
| Vue Router | 4.5 | 路由 |
| Axios | 1.7 | HTTP 请求（统一封装在 `src/utils/request.js`） |

## 快速开始

```bash
npm install
npm run dev          # http://localhost:5173
npm run build        # 产物输出到 dist/
```

**前置条件**：后端 `kangjian-cloud-server` 需运行在 **8080**（Vite 已配置 `/api`、`/files` 代理，无需处理跨域）。

## 目录结构

```
src/
├── api/          接口定义(packages / categories / stores / auth / cart ...)
├── components/   可复用组件
├── layout/       页面框架(CustomerLayout：顶部导航 + 页脚)
├── router/       路由表 + 登录守卫
├── store/        Pinia(user 登录态 / cart 购物车)
├── styles/       全局样式
├── utils/        request.js(axios 封装) / auth.js(token 存取)
└── views/        页面
    ├── Home.vue           首页
    ├── PackageList.vue    套餐列表(分类筛选)
    ├── PackageDetail.vue  套餐详情
    ├── Login.vue          登录 / 注册(两个 Tab)
    └── ...
```

## 已实现功能

- [x] 套餐列表（分类筛选、分页）
- [x] 套餐详情
- [x] **注册**（邮箱验证码 + 设置密码，注册即登录）
- [x] **登录**（邮箱 / 用户名 + 密码）
- [x] token 自动携带（axios 请求拦截器）+ 401 自动跳登录
- [ ] 购物车
- [ ] 下单 / 支付
- [ ] 预约 / 体检报告

## 约定

- 后端统一返回 `{code, msg, data}`，`code === 200` 为成功
- token 存在 `localStorage.kj_c_token`，用户信息存 `localStorage.kj_c_user`
- 请求头：`Authorization: Bearer <token>`