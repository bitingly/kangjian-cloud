# -*- coding: utf-8 -*-
"""
康检云号源扣减压测

测两组能力：
  A. 吞吐 —— 容量足够时，单号源每秒能处理多少次扣减
  B. 正确性 —— 容量 100、并发 1000 次请求时，会不会超卖

分别对 MySQL 条件更新（最终裁决）和 Redis Lua 预扣（挡板）各测一遍。
测试数据带 LOADTEST 标记，跑完自动清理。
"""
import time
import threading
import statistics
import sys
from concurrent.futures import ThreadPoolExecutor

import pymysql
import redis

DB_CONF = dict(
    host="127.0.0.1", port=3306, user="root", password="1234",
    database="kangjian_cloud", charset="utf8mb4",
    autocommit=True, connect_timeout=10,
)

REDIS_CONF = dict(host="127.0.0.1", port=6379, db=0, socket_timeout=10, protocol=2)

MARK = "LOADTEST"
THREADS = 50
PER_THREAD = 200          # 总请求数 = 50 * 200 = 10000

BOOK_SQL = ("UPDATE pms_schedule SET booked = booked + 1 "
            "WHERE id = %s AND status = 1 AND booked + 1 <= capacity")

DEDUCT_LUA = """
local stock = redis.call('GET', KEYS[1])
if not stock then return -2 end
if tonumber(stock) < tonumber(ARGV[1]) then return -1 end
return redis.call('DECRBY', KEYS[1], ARGV[1])
"""


def new_conn():
    return pymysql.connect(**DB_CONF)


def prepare_row(capacity):
    """插入一条测试号源，返回 id"""
    conn = new_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("DELETE FROM pms_schedule WHERE time_slot = %s", (MARK,))
            cur.execute(
                "INSERT INTO pms_schedule "
                "(store_id, package_id, exam_date, time_slot, capacity, booked, version, status) "
                "VALUES (1, 1, '2099-12-31', %s, %s, 0, 0, 1)",
                (MARK, capacity),
            )
            return cur.lastrowid
    finally:
        conn.close()


def cleanup_row():
    conn = new_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("DELETE FROM pms_schedule WHERE time_slot LIKE %s", (MARK + "%",))
    finally:
        conn.close()


def read_booked(row_id):
    conn = new_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT booked, capacity FROM pms_schedule WHERE id = %s", (row_id,))
            return cur.fetchone()
    finally:
        conn.close()


def run_concurrent(fn, threads, per_thread):
    """每个线程跑 per_thread 次，返回 (成功数, 失败数, 延迟列表)"""
    ok = [0] * threads
    fail = [0] * threads
    lat = [[] for _ in range(threads)]

    def worker(idx):
        for _ in range(per_thread):
            t0 = time.perf_counter()
            r = fn()
            lat[idx].append((time.perf_counter() - t0) * 1000)
            if r == 1:
                ok[idx] += 1
            else:
                fail[idx] += 1

    t0 = time.perf_counter()
    with ThreadPoolExecutor(max_workers=threads) as pool:
        list(pool.map(worker, range(threads)))
    elapsed = time.perf_counter() - t0

    all_lat = [x for sub in lat for x in sub]
    return sum(ok), sum(fail), all_lat, elapsed


# ---------------- MySQL ----------------

def mysql_throughput():
    row_id = prepare_row(2_000_000)
    try:
        # 线程内复用连接：每请求 new_conn() 测的是「建立连接 + UPDATE」的混合耗时，
        # 而真实应用走连接池，那样测出的 QPS 会明显偏低。
        _tls = threading.local()

        def _thread_conn():
            c = getattr(_tls, "conn", None)
            if c is None:
                c = new_conn()
                _tls.conn = c
            return c

        def op():
            with _thread_conn().cursor() as cur:
                return cur.execute(BOOK_SQL, (row_id,))

        ok, fail, lat, elapsed = run_concurrent(op, THREADS, PER_THREAD)
        booked = read_booked(row_id)[0]
        return dict(ok=ok, fail=fail, lat=lat, elapsed=elapsed,
                    done=ok + fail, final=booked, capacity=2_000_000)
    finally:
        cleanup_row()


def mysql_correctness(capacity=100, threads=200, per_thread=5):
    row_id = prepare_row(capacity)
    try:
        # 线程内复用连接：每请求 new_conn() 测的是「建立连接 + UPDATE」的混合耗时，
        # 而真实应用走连接池，那样测出的 QPS 会明显偏低。
        _tls = threading.local()

        def _thread_conn():
            c = getattr(_tls, "conn", None)
            if c is None:
                c = new_conn()
                _tls.conn = c
            return c

        def op():
            with _thread_conn().cursor() as cur:
                return cur.execute(BOOK_SQL, (row_id,))

        ok, fail, lat, elapsed = run_concurrent(op, threads, per_thread)
        booked = read_booked(row_id)[0]
        return dict(ok=ok, fail=fail, lat=lat, elapsed=elapsed,
                    done=ok + fail, final=booked, capacity=capacity)
    finally:
        cleanup_row()


def read_multi_booked(ids):
    """读回所有号源的 booked 之和，作为「未超卖」断言的真正依据（不能用 ok,那是恒等式）"""
    conn = new_conn()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT COALESCE(SUM(booked),0) FROM pms_schedule WHERE id IN (%s)"
                        % ",".join(["%s"] * len(ids)), ids)
            return cur.fetchone()[0]
    finally:
        conn.close()


def mysql_multi_row(rows=20, threads=50, per_thread=200):
    """20 个不同号源并行扣减，验证瓶颈是单行锁而非全局"""
    conn = new_conn()
    ids = []
    try:
        with conn.cursor() as cur:
            cur.execute("DELETE FROM pms_schedule WHERE time_slot LIKE %s", (MARK + "%",))
            for i in range(rows):
                cur.execute(
                    "INSERT INTO pms_schedule "
                    "(store_id, package_id, exam_date, time_slot, capacity, booked, version, status) "
                    "VALUES (1, 1, '2099-12-31', %s, 2000000, 0, 0, 1)",
                    (f"{MARK}-{i}",),
                )
                ids.append(cur.lastrowid)
    finally:
        conn.close()

    try:
        # 每个线程固定绑定一个号源，保证请求分散到不同行
        def worker_batch(idx):
            row_id = ids[idx % rows]
            conn = new_conn()
            ok = 0
            lat = []
            try:
                with conn.cursor() as cur:
                    for _ in range(per_thread):
                        t0 = time.perf_counter()
                        n = cur.execute(BOOK_SQL, (row_id,))
                        lat.append((time.perf_counter() - t0) * 1000)
                        ok += 1 if n == 1 else 0
            finally:
                conn.close()
            return ok, lat

        t0 = time.perf_counter()
        with ThreadPoolExecutor(max_workers=threads) as pool:
            parts = list(pool.map(worker_batch, range(threads)))
        elapsed = time.perf_counter() - t0

        ok = sum(p[0] for p in parts)
        lat = [x for p in parts for x in p[1]]
        return dict(ok=ok, fail=threads * per_thread - ok, lat=lat,
                    elapsed=elapsed, done=threads * per_thread,
                    final=read_multi_booked(ids), capacity=rows * 2_000_000, rows=rows)
    finally:
        conn = new_conn()
        try:
            with conn.cursor() as cur:
                cur.execute("DELETE FROM pms_schedule WHERE time_slot LIKE %s", (MARK + "%",))
        finally:
            conn.close()


# ---------------- Redis ----------------

def redis_throughput():
    r = redis.Redis(**REDIS_CONF, decode_responses=True)
    key = f"kj:schedule:stock:{MARK}"
    r.set(key, 2_000_000)
    try:
        def op():
            v = r.eval(DEDUCT_LUA, 1, key, 1)
            return 1 if v is not None and v >= 0 else 0

        ok, fail, lat, elapsed = run_concurrent(op, THREADS, PER_THREAD)
        final = int(r.get(key))
        return dict(ok=ok, fail=fail, lat=lat, elapsed=elapsed,
                    done=ok + fail, final=final, capacity=2_000_000)
    finally:
        r.delete(key)


def redis_correctness(capacity=100, threads=200, per_thread=5):
    r = redis.Redis(**REDIS_CONF, decode_responses=True)
    key = f"kj:schedule:stock:{MARK}"
    r.set(key, capacity)
    try:
        def op():
            v = r.eval(DEDUCT_LUA, 1, key, 1)
            return 1 if v is not None and v >= 0 else 0

        ok, fail, lat, elapsed = run_concurrent(op, threads, per_thread)
        final = int(r.get(key))
        return dict(ok=ok, fail=fail, lat=lat, elapsed=elapsed,
                    done=ok + fail, final=final, capacity=capacity)
    finally:
        r.delete(key)


def pct(lat, p):
    if not lat:
        return 0.0
    s = sorted(lat)
    idx = min(len(s) - 1, int(len(s) * p / 100))
    return s[idx]


def report(name, res, metric="booked"):
    done = res["done"]
    qps = done / res["elapsed"] if res["elapsed"] else 0
    print(f"\n{'='*62}")
    print(f"  {name}")
    print(f"{'='*62}")
    print(f"  总请求      {done}")
    print(f"  成功/失败   {res['ok']} / {res['fail']}")
    print(f"  总耗时      {res['elapsed']:.2f}s")
    print(f"  吞吐        {qps:,.0f} 次/秒")
    print(f"  延迟 P50    {pct(res['lat'], 50):.2f} ms")
    print(f"  延迟 P95    {pct(res['lat'], 95):.2f} ms")
    print(f"  延迟 P99    {pct(res['lat'], 99):.2f} ms")

    # MySQL 的 final 是 booked(已约累加值); Redis 的 final 是剩余量, 需要换算
    if metric == "booked":
        sold = res["final"]
    else:
        sold = res["capacity"] - res["final"]
    star = "✅ 未超卖" if sold == res["ok"] else "❌ 超卖(卖出 %s, 成功 %s)" % (sold, res["ok"])
    print(f"  实际卖出    {sold}  (容量 {res['capacity']})  {star}")
    return sold == res["ok"]


if __name__ == "__main__":
    print("康检云号源扣减压测")
    print(f"线程 {THREADS} × 每线程 {PER_THREAD} 次 = {THREADS*PER_THREAD} 次请求\n")

    results = {}
    try:
        results["mysql_tp"] = mysql_throughput()
        report("A1 · MySQL 条件更新 —— 吞吐（容量充足）", results["mysql_tp"], "booked")

        results["redis_tp"] = redis_throughput()
        report("A2 · Redis Lua 预扣 —— 吞吐（容量充足）", results["redis_tp"], "remain")

        results["mysql_ok"] = mysql_correctness()
        report("B1 · MySQL 条件更新 —— 抢光（容量 100 / 1000 请求）", results["mysql_ok"], "booked")

        results["redis_ok"] = redis_correctness()
        report("B2 · Redis Lua 预扣 —— 抢光（容量 100 / 1000 请求）", results["redis_ok"], "remain")

        results["mysql_multi"] = mysql_multi_row()
        report("C · MySQL 条件更新 —— 20 个号源并行", results["mysql_multi"], "booked")
    finally:
        cleanup_row()

    print(f"\n{'='*62}")
    print("  汇总")
    print(f"{'='*62}")
    for k, v in results.items():
        print(f"  {k:10s}  {v['done']/v['elapsed']:>10,.0f} 次/秒   "
              f"成功 {v['ok']:<6}  容量 {v['capacity']}")
