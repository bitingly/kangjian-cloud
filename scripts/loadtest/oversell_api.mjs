#!/usr/bin/env node
/**
 * 号源超卖 · 接口级压测（两阶段）
 *
 * 分工：
 *   loadtest_oversell.py  压【组件】：MySQL 条件更新 / Redis Lua 预扣 —— 证明这两段代码本身没并发 bug
 *   本脚本                压【接口】：POST /api/c/appointments —— 证明整条链路（Redis 预扣 → 库条件更新 →
 *                         事务回滚补偿）在真实并发下也只卖出 capacity 个号
 *
 * 为什么用「单用户 + N 张已支付订单」：
 *   超卖的争用点在 pms_schedule 的【同一行】，与请求来自几个用户无关；
 *   而批量注册会触发短信接口限流（这本身是好现象），所以用 1 个账号建 N 单。
 *
 * 用法：
 *   node oversell_api.mjs prepare   注册 1 个账号 → 反复「加购 → 下单 → 清购物车」建 N 单，状态写文件
 *   <外部 SQL 把 N 张订单置为已支付>
 *   node oversell_api.mjs attack    预热号源 → 同时发起 N 个约号 → 输出 RESULT_JSON
 *
 * 环境变量：BASE_URL(8080) DATE(2099-12-31) SLOT(LOADTEST) PACKAGE_ID(1) STORE_ID(1)
 *           ORDERS(20 也就是并发请求数) CAPACITY(10) STATE(状态文件)
 */
import { writeFileSync, readFileSync } from 'node:fs';

const BASE = process.env.BASE_URL || 'http://127.0.0.1:8080';
const DATE = process.env.DATE || '2099-12-31';
const SLOT = process.env.SLOT || 'LOADTEST';
const PACKAGE_ID = Number(process.env.PACKAGE_ID || 1);
const STORE_ID = Number(process.env.STORE_ID || 1);
const ORDERS = Number(process.env.ORDERS || 20);
const CAPACITY = Number(process.env.CAPACITY || 10);
const STATE = process.env.STATE || 'loadtest-state.json';
const phase = process.argv[2] || 'prepare';

async function api(path, { method = 'GET', token, body } = {}) {
  const headers = { 'Content-Type': 'application/json; charset=utf-8' };
  if (token) headers.Authorization = 'Bearer ' + token;
  const t0 = performance.now();
  let httpStatus = 0, json = null, text = '';
  try {
    const res = await fetch(BASE + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
    httpStatus = res.status; text = await res.text();
    try { json = JSON.parse(text); } catch {}
  } catch (e) { httpStatus = -1; text = String(e && e.message); }
  return { httpStatus, json, text, ms: performance.now() - t0, code: json?.code, msg: json?.msg };
}
const pct = (a, p) => { if (!a.length) return 0; const s = [...a].sort((x, y) => x - y); return +s[Math.min(s.length - 1, Math.floor(s.length * p / 100))].toFixed(2); };

if (phase === 'prepare') {
  const runId = Date.now().toString(36);
  const email = `lt_${runId}@loadtest.local`;
  console.log(`[prepare] BASE=${BASE} 目标订单数=${ORDERS} DATE=${DATE} SLOT=${SLOT}`);
  // 优先复用已有账号（批量注册会触发短信接口限流，那是限流生效的正常现象）
  let token = null;
  const ACCOUNT = process.env.ACCOUNT, PASSWORD = process.env.PASSWORD || 'abc123456';
  if (ACCOUNT) {
    const lg = await api('/api/c/auth/login', { method: 'POST', body: { account: ACCOUNT, password: PASSWORD } });
    token = lg.json?.data?.token;
    if (!token) { console.error('登录失败:', lg.text.slice(0, 240)); process.exit(1); }
    console.log(`[prepare] 复用已有账号 ${ACCOUNT}`);
  } else {
    const sms = await api('/api/c/auth/sms', { method: 'POST', body: { email } });
    const code = sms.json?.data?.mockCode;
    if (!code) { console.error('拿不到 mockCode(可能是短信接口限流):', sms.text.slice(0, 160)); process.exit(1); }
    const reg = await api('/api/c/auth/register', { method: 'POST', body: { username: `lt_${runId}`, email, code, password: 'abc123456', confirmPassword: 'abc123456' } });
    token = reg.json?.data?.token;
    if (!token) { console.error('注册失败:', reg.text.slice(0, 240)); process.exit(1); }
    console.log(`[prepare] 已注册 ${email}`);
  }

  const orders = [];
  for (let i = 0; i < ORDERS; i++) {
    await api('/api/c/cart', { method: 'POST', token, body: { packageId: PACKAGE_ID } });
    const ord = await api('/api/c/orders', { method: 'POST', token, body: { storeId: STORE_ID, idempotentKey: `lt-${runId}-${i}` } });
    const orderNo = ord.json?.data?.orderNo;
    if (!orderNo) { console.error(`第 ${i} 单下单失败:`, ord.text.slice(0, 240)); process.exit(1); }
    orders.push(orderNo);
    // 清空购物车，否则下一次加购会命中「已在购物车中」
    const cart = await api('/api/c/cart', { token });
    for (const it of (Array.isArray(cart.json?.data) ? cart.json.data : [])) {
      await api('/api/c/cart/' + it.id, { method: 'DELETE', token });
    }
  }
  writeFileSync(STATE, JSON.stringify({ runId, email, token, orders, date: DATE, slot: SLOT, packageId: PACKAGE_ID, storeId: STORE_ID, capacity: CAPACITY }, null, 2), 'utf8');
  console.log(`[prepare] 完成：${orders.length} 张订单已写入 ${STATE}`);
  console.log('ORDERS_JSON:' + JSON.stringify(orders));
  process.exit(0);
}

if (phase === 'attack') {
  const st = JSON.parse(readFileSync(STATE, 'utf8'));
  const { date, slot, capacity } = st;
  // 兼容两种状态文件：items[{orderNo,token}] 或 orders[]+token
  const jobs = st.items && st.items.length
    ? st.items.map(it => ({ orderNo: it.orderNo, token: it.token }))
    : st.orders.map(o => ({ orderNo: o, token: st.token }));
  // 预热号源（读排期触发 Redis warmUp）
  await api(`/api/c/schedules?packageId=${st.packageId ?? 1}&storeId=${st.storeId ?? 1}&date=${date}`, { token: jobs[0].token });
  console.log(`[attack] 同一时刻发起 ${jobs.length} 个约号请求（同一号源，容量 ${capacity}）`);

  const t0 = performance.now();
  const results = await Promise.all(jobs.map((job, i) => api('/api/c/appointments', {
    method: 'POST', token: job.token,
    body: { orderNo: job.orderNo, date, timeSlot: slot, memberName: '压测用户', phone: '138000' + String(10000 + i).slice(-5) },
  })));
  const elapsed = performance.now() - t0;
  const orders = jobs.map(j => j.orderNo);

  const ok = results.filter(r => r.code === 200);
  const soldOut = results.filter(r => r.code === 400 && /约满/.test(r.msg || ''));
  const other = results.filter(r => r.code !== 200 && !(r.code === 400 && /约满/.test(r.msg || '')));
  const httpBad = results.filter(r => r.httpStatus !== 200);
  const lats = results.map(r => r.ms);
  const summary = {
    capacity, requests: orders.length, success: ok.length, soldOut: soldOut.length,
    other: other.length, httpNotOk: httpBad.length,
    elapsedMs: +elapsed.toFixed(0), rps: +(orders.length / (elapsed / 1000)).toFixed(1),
    p50: pct(lats, 50), p95: pct(lats, 95), p99: pct(lats, 99),
    otherSamples: [...new Set(other.slice(0, 5).map(r => `code=${r.code} msg=${r.msg}`))],
    runId: st.runId, orderNos: orders,
  };
  console.log(`[attack] 成功 ${summary.success} / 约满 ${summary.soldOut} / 其它 ${summary.other} / 非200 ${summary.httpNotOk}`);
  console.log(`[attack] 耗时 ${summary.elapsedMs}ms  吞吐 ${summary.rps}/s  P50 ${summary.p50}ms  P95 ${summary.p95}ms  P99 ${summary.p99}ms`);
  if (summary.otherSamples.length) console.log('[attack] 其它失败样例: ' + summary.otherSamples.join(' | '));
  console.log('RESULT_JSON:' + JSON.stringify(summary));
  if (summary.success !== capacity) { console.log(`[断言] ❌ 成功 ${summary.success} ≠ 容量 ${capacity}`); process.exitCode = 2; }
  else if (summary.other || summary.httpNotOk) { console.log('[断言] ❌ 有非「已约满」类失败'); process.exitCode = 3; }
  else console.log('[断言] ✅ 成功数 = 容量，其余全部是「已约满」，无 500');
}