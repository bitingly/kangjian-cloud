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

- **号源不超卖** — Redis 预扣当挡板、MySQL 条件更新做最终裁决；200 线程并发实测，容量 100 卖出 100，不多不少。
- **下单不重复** — 「客户 + 幂等键」唯一索引兜底，并发重复提交在事务内捕获冲突后回查已有订单返回。
- **价格能解释** — 定价规则是管理端写的 QLExpress 脚本，按 `priority` 串成一条价格链；每条规则的「改前价 → 改后价」随整单快照落库，事后能倒推出这单为什么收这个价。
- **关单不靠定时扫** — Redis ZSet 存到期时间，Lua 把「取任务 + 删任务」合成一个原子操作；扫表降级为 5 分钟兜底。
- **退款不占数据库连接** — 渠道 HTTP 调用移出事务，三段状态机，请求号幂等，失败留痕供人工处理。
- **缓存三防都做了** — 空值标记防穿透、TTL 随机抖动防雪崩、Redisson 互斥重建防击穿，Redis 异常时整体降级直查库。
- **权限落到接口** — 「用户 → 角色 → 菜单」三级授权，`/api/admin/{域}` 的读/写由权限点判定，前端藏的按钮手动发请求也会 403。

---

## 功能

**客户端（web-c）**

- 套餐：按分类浏览、查看检查组与项目明细
- 交易：购物车、下单、支付（Mock 渠道 / 支付宝沙箱）、取消、退款
- 预约：选择门店、日期、时段；支持改约与取消
- 到店：出示 6 位签到码，由前台核销
- 报告：列表、分组查看检查结果与结论、导出 Excel
- 账户：注册（邮箱验证码）、登录、个人资料

**管理端（web-mis）**

- 工作台：今日订单、待办事项、趋势图
- 业务域管理：套餐、分类、门店、排班、优惠券、活动、规则、客户、用户、预约、签到、报告，共 12 个域的统一增删改查
- 履约：签到核销、叫号、开始检查、完成并归档
- 报告：逐项录入检查结果、自动判异常、审核出报告、导出 xlsx
- 系统：员工与角色、操作日志（谁在什么时候改了哪个套餐，参数已脱敏）
- 权限：员工挂角色（`super_admin` / `operator`），菜单与按钮按权限点显隐

---

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.9、Spring Validation、Spring AOP、QLExpress 4（定价规则） |
| 数据 | MySQL 8、Redis 7（StringRedisTemplate + Redisson）、Flyway |
| 安全 | JWT、认证拦截器 + 权限拦截器、BCrypt、接口级 RBAC、注解式接口限流（Redis 固定窗口）、登录防爆破（IP + 账号两层）、操作日志审计 |
| 运维 | Spring Boot Actuator（`/actuator/health` 探活，只探 DB 与 Redis） |
| 支付 | 支付宝沙箱（电脑网站支付）+ Mock 渠道 |
| 文档导出 | Apache POI 5.4（结构化体检报告 xlsx） |
| 前端 | Vue 3、Element Plus、ECharts、Vite、Axios |
| 文档 | SpringDoc OpenAPI 3（Swagger UI） |

---

## 目录结构

```
kangjian-cloud/
├── server/     后端：Spring Boot 3.5 + MyBatis-Plus + MySQL + Redis（201 个类，约 1.5 万行）
├── web-c/      客户端：Vue 3 + Element Plus（14 个页面）
├── web-mis/    管理端：Vue 3 + Element Plus + ECharts（18 个页面）
└── deploy/     Docker Compose 编排与部署脚本
```

后端按业务域分包，每个域自带 `controller / service / mapper / entity / dto / vo`：

```
com.kangjian.cloud
├── common/        统一返回体、业务异常、全局异常处理、掩码工具
├── config/        Web 配置、MyBatis-Plus、Jackson、支付与邮件属性
├── security/      JWT 签发解析、认证拦截器、权限拦截器与权限点服务、当前用户上下文
├── auth/          登录注册、邮箱验证码、登录失败锁定
├── customer/      客户档案
├── product/       分类、套餐、门店、排班、优惠券
├── pricing/       定价规则引擎（QLExpress 价格链）、规则命中明细
├── cart/          购物车
├── order/         下单、取消、查询、超时关单（延迟队列 + 扫表兜底）、整单快照
├── payment/       渠道抽象、支付单、退款执行
├── appointment/   预约、改约、取消、重复校验
├── checkin/       签到核销与排队号
├── report/        报告生成、结构化录入与异常判定、审核、xlsx 导出、查询
├── exam/          体检记录
└── admin/         管理端框架、运营操作、统计、RBAC 实体与 Mapper、操作日志切面与日志查询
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

下单时按「客户 + 幂等键」写入，配合数据库唯一索引兜底。顺序重试走「快查命中直接返回」；两个请求并发进来都没查到、同时插入时，唯一索引干掉后到的那条，在同一个事务里捕获冲突再回查已有订单返回——失败的那条 `INSERT` 只回滚它自己这条语句（InnoDB 语句级回滚），事务本身还能继续用。

回查用的是加锁读（`limit 1 for share`），不是普通 `SELECT`。MySQL 默认隔离级别是 REPEATABLE READ，本事务开头的幂等快查已经建立了一致性快照，并发事务后提交的那行对普通 `SELECT` 不可见——回查会返回 `null`，把「返回已有订单」退化成「下单冲突，请稍后重试」。实测：

```
A1 普通读（快照前）            0
A2 普通读（并发事务已提交）    0   ← 快照挡住了
A3 加锁读 FOR SHARE            1
```

冲突也可能来自订单号（`KJ` + 秒级时间 + 3 位随机，同秒同用户下单有 1/1000 概率碰撞）。这种情况按幂等键回查不到，直接提示用户重试，不换号重插——把「重复下单」和「订单号重复」混在一起处理，只会更难查。

**定价规则链**

`mkt_rule` 里存的是管理员在 MIS 写的 QLExpress 脚本，契约是一条：入参 `price`，返回折后价。

```
return price * 0.9;                              // 会员 9 折
return price >= 500 ? price - 100 : price;       // 满 500 减 100
```

引擎按 `priority` 升序把它们串起来，上一条的输出就是下一条的输入——所以「先打折再满减」和「先满减再打折」是两个不同的金额，顺序本身就是业务语义。

四个边界是硬要求：**只降不升**（返回价高于入参价视为配错，本条作废）、**不为负**（按 0 处理）、**异常即跳过**（语法错、超时、返回非数字都只 warn，规则是营销配置，配错不能让用户下不了单）、**隔离 + 超时**（脚本跑在 `QLSecurityStrategy.isolation()` 下，拿不到反射与类加载，每条限时 100ms，卡住 `while(true)` 这类写法）。

金额合账是三段：套餐原价 → 规则链 → 优惠券。券的门槛按**原价**判断，不与折后价比较——否则规则先打了 8 折，一张「满 500 可用」的券就会因为折后 400 被拒，用户无法理解。

**整单快照**

下单那一刻把「门店 + 套餐明细 + 三段金额 + 规则命中明细」序列化成 JSON 写进 `oms_order_snapshot`（`uk_snapshot_order_type` 保证一单一类型只有一条）。

套餐可以改名调价、规则可以改脚本停用，事后光看订单表的三个金额倒推不出优惠的来历；快照里的 `ruleHits` 记着每条规则的「改前价 → 改后价」，是客诉与对账时唯一能还原现场的东西。序列化失败只记 ERROR 不阻断下单——快照是审计辅助，不能因为一个 JSON 问题让用户付不了款。

**接口级权限**

权限模型是「用户 → 角色 → 菜单 → 权限点」，权限点长这样：`admin:package:read` / `admin:package:write`。

`AuthInterceptor` 只判断「是不是管理员」，`PermissionInterceptor` 再判断「这个管理员能做什么」。权限点由路径推导，不在 60 多个方法上逐个打注解：

```
GET  /api/admin/{域}        → admin:{域}:read
其它 /api/admin/{域}/...    → admin:{域}:write
```

12 个业务域的增删改查本来就收敛在一个 Controller 上，路径就是域；逐个写注解等于把同一份信息抄一遍，抄漏一个就是一个权限漏洞。所以规则集中在一个方法里，改一处即可。

内建管理员（`super_admin`）拿通配 `*`，不依赖授权表配了多少行——种子数据漏配就「管理员进不去自己后台」，那是比权限过宽更难查的故障。权限点缓存 60 秒，改角色时主动失效该用户。

前端拿登录返回的 `permissions` 控制菜单与按钮显隐，但那只是体验：12 个业务页共用的 `CrudTable` 按 `admin:{domain}:write` 藏掉新增/编辑/删除，手动构造请求照样 403。

**操作日志**

写操作由 `@OperLog(type = BusinessType.CREATE)` 声明，AOP 在 `finally` 里落库：

```
请求 → 业务方法 → finally 写 sys_oper_log
                    成功：status=1
                    异常：status=0 + 错误信息（截断 1900）
```

状态是 `error == null ? 1 : 0` —— **1 是成功、0 是失败**，和常见的 `0 正常 / 1 失败` 相反，前端 `statusText` 按这个口径翻译，写统计脚本时别想当然。

标题默认不写，由 URI 的域反查 `AdminCrudHandler.displayName()`——12 个业务域的标题在注册表里本来就有一份，再让每个方法手写一遍 `title = "新增套餐"`，等于同一份信息抄第三遍。

落库走 `REQUIRES_NEW` 独立事务。这一条是必须的：业务失败时主事务要回滚，如果日志跟着回滚，「管理员删不掉某个套餐、连删三次都报错」这件事就查不到了——而失败的操作恰恰是最需要留痕的。

参数序列化前过一遍 `OperLogSanitizer`：Jackson `valueToTree` 转成树，按 key 递归脱敏（`password` / `pwd` / `token` / `idCard` / `phone` / `secret` …一律 `***`），整体截断 4000 字符，`MultipartFile`、`ServletRequest` 这类不可序列化也不该留的参数直接跳过。新建员工那条日志落到库里是 `{"username":"zhangsan","password":"***"}`。

只给写操作和几个关键动作（签到核销、叫号、完成体检、报告录入 / 审核 / 导出）打注解，读接口一律不记——查询日志会把日志表写满，而被写满的审计表等于没有。导出这类流式响应的接口标 `saveParams = false`，参数本来也序列化不出有意义的东西。

**接口限流**

```java
@RateLimit(permits = 5, window = 60, dimension = RateLimitDimension.USER)
```

`RateLimiter` 把「自增 + 设过期」压成一个 Lua 脚本，一次往返拿回「是否放行、当前计数、剩余毫秒」三件事。分成 `INCR` 再 `EXPIRE` 两次调用，中间进程挂掉就会留下一个永不过期的计数器，那个用户从此一直 429——所以要原子。

维度三选一：`USER`（按登录用户）、`IP`、`GLOBAL`（全站总量，比如导出这种重 IO 的接口）。`USER` 维度未登录时降级按 IP 计，否则拿不到身份就等于不限流。

超限抛 `429`，消息里带重新可试的秒数（`retryAfterMs` 向上取整）。切面 `@Order` 提到最前，先于事务和业务逻辑，被挡下的请求不进业务代码、不占数据库连接。

Redis 异常时 **fail-open**：放行并标记 degraded。限流是保护措施，不能反过来变成单点——Redis 抖一下全站不能下单，比少挡几个请求严重得多。

窗口用的是固定窗口，窗口交界处存在瞬时双倍（59 秒和 61 秒各打 5 次，两秒内过 10 次）。选它是因为计数能用一条 `INCR` 核对、出问题一眼能复现；滑动窗口要维护 zset 并清理，成本和可观测性在这一档业务上不划算。

登录入口的 IP 限流也走同一个 `RateLimiter`（`LoginAttemptService.checkIp`，20 次/分钟/IP），不是另一套手写的 `INCR`。原先那里就是「自增」和「设过期」两次调用——同一个坑换了个地方复现：中间断一次，该 IP 的计数只增不减，从此**每次登录都被判超限**，而它可能只是公司出口 IP，一批人全登不进来。顺带统一了错误码：两层限流现在都返回 `429`，而不是一个 429、一个 400。

登录还有第二层按账号的规则（`max-fail=5` 失败锁 10 分钟），两者分工不同：IP 层是**入口保护**（成功失败都计数，挡脚本撞库），账号层是**业务规则**（只管失败次数）。只有账号锁挡不住「换着用户名撞库」，只有 IP 限流挡不住「分布式 IP 打同一个账号」，所以要两层。

**结构化报告**

体检报告只有一条链路：生成报告单 → 医生逐项录入 → 审核 → 导出 xlsx。早期还并存一条「机构出 PDF、管理端上传、客户端下载原件」的路，两条链路各自维护自己的状态，`app_report.status` 说"已上传"、体检记录说"待审核"，页面到底信谁全凭实现者记得改哪一处，后来整条 PDF 链路被下线。

明细落 `app_report_item`，本轮加了 `item_id`（对应套餐项目）与 `result_type`，并用 `uk_report_item(report_id, item_id)` 约束一单一项。录入时只接受本套餐内的 `itemId`，重复项直接拒绝；已审核的报告不能再改。

录入是**全量覆盖**（先删后插），所以这里有个容易被误判的点：`uk_report_item` 只保证「一份报告里同一项目只有一行」，它**不是**并发保护。两位医生同时录同一份报告时，后提交的那位会先 `DELETE` 掉前一位刚插的行（`DELETE` 是当前读）再插自己的，唯一键根本管不着，结果是静默覆盖、谁都不报错。真正的保护是 `app_exam_record.version`（V26 加的乐观锁）：明细写完之后更新体检记录时带 `WHERE id=? AND version=?`，版本过期则影响 0 行，事务整体回滚（含它刚删插的明细），前端收到「报告已被他人修改，请刷新后重新录入」。宁可让后到的人重来一次，也不能把别人录的东西吞掉。

异常判定全在 `ReportItemAnalyzer` 一个口子里，按类型分三路：

```
RANGE      血红蛋白 108，参考 115-150       → LOW
BP_RANGE   血压 138/88，参考 90-140/60-90   → 正常（双区间都要判）
QUAL       定性，阴性/阳性                   → POSITIVE / NORMAL
TEXT       描述型、图片型                     → 不判定
```

解析不出参考范围的一律判**正常**。这条看着反直觉，但反过来更糟：解析失败就报异常，一份格式略有差异的报告会满屏飘红，医生要逐条复核，报告的可信度直接崩掉。宁可漏报，不可误报——漏报由医生审核兜底，误报没有兜底。

审核是导出的前置条件：`ReportExportService` 只放行 `app_exam_record.status == 3`，录入中的报告导不出去。

状态机只有一个来源：`app_exam_record.status`（`0 未开始 / 1 录入中 / 2 待审核 / 3 已审核`）。`app_report.status` 那套 `0 待上传 / 2 已上传` 的 PDF 语义随功能下线废弃——两套状态混在一处，就成了「文件传了但还没审核」时查不出到底卡在谁身上。列还留在库里（历史数据不动），代码不读也不写。生成报告时把 exam 置 0 而不是 3：置 3 的话医生一进录入页就被当成已审核锁在门外。

导出用 POI 直接写 `XSSFWorkbook`：同检查组跨行合并且组名只出现一次，表头冻结，末尾追加结论、建议与医生签字行。合并区数量、单元格文本在 `ReportExcelExporterTest` 里读回来逐项断言，不靠肉眼看导出文件对不对。

**号源防超卖**

扣减号源是一条带条件的更新语句：

```sql
UPDATE pms_schedule SET booked = booked + #{count}
WHERE id = #{id} AND status = 1 AND booked + #{count} <= capacity
```

判断与写入在同一条 SQL 中完成，靠行锁保证并发下不会超卖；影响行数为 0 即视为号源不足。

在它前面还有一层 Redis 预扣（`ScheduleStockService`）：Lua 脚本把「读余量 + 扣减」合成原子操作，把绝大多数明显没号的请求挡在数据库之外。Redis 只当挡板——扣成功还要走库，库没扣成要立刻回补；库扣成但事务回滚，靠 `afterCompletion(ROLLED_BACK)` 补回。Redis 挂了熔断 30 秒、全部直连数据库，功能照常，只是少一层挡板。

这条结论不是推理出来的，是跑出来的。`ScheduleConcurrencyTest` 在真实 MySQL 上开 200 个线程同时抢同一个容量 100 的号源，SQL 直扣与 Redis 预扣两条路径各测一遍：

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

Flyway 管理全部 DDL，当前 V1 → V26。空库启动自动建表并灌入演示数据，不需要手动执行 SQL。

迁移脚本里**不写 `CREATE DATABASE` / `USE`**：建库交给运行环境，Flyway 只往「当前连接的库」里建表。早期版本在 V1 里写死了 `USE kangjian_cloud`，导致连到任何别名的库（测试库、改过库名的部署）时表会被悄悄建到 `kangjian_cloud`，本库一张表都没有、V2 的 seed 随即报「表不存在」。这个问题已经修掉；从旧版本升级的开发机需要执行一次 `flyway repair`（见下方「从旧版本升级」）。

**健康检查**

`GET /actuator/health` 返回 `{"status":"UP"}` 或 503。探的**不是端口通不通**，而是 Spring Boot 真的去 ping MySQL 和 Redis——「进程活着但连不上库」是最常见的假活，只探端口的话容器会一直显示 healthy，流量照样往里打。

只暴露 `health` 与 `info` 两个端点。`env` / `beans` / `heapdump` 这些等于把配置、Bean 依赖图和内存快照敞开，没有任何理由在服务端口上开；nginx 也只反代 `/api`、`/files`、`/ws`，`/actuator` 出不了公网。

有一个必须关掉的指示器：`management.health.mail.enabled=false`。项目引了 `spring-boot-starter-mail`，actuator 会把 `MailHealthIndicator` 一起注册进来，SMTP 没配好就报 DOWN，**把整个服务判成不可用**。邮件只是注册验证码的可选通道，它挂了不该让体检中心停业、被负载均衡摘掉。

`deploy/docker-compose.yml` 里 backend 的 healthcheck 打的就是这个端点（`curl -fsS localhost:8080/actuator/health`），`start_period: 90s` 留给 Flyway 跑完空库的 26 个脚本；web 容器用 `depends_on: condition: service_healthy` 等后端真的能干活再起，避免一起来就对着 502 反代。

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

不需要手动建表：启动时 Flyway 会执行 `server/src/main/resources/db/migration` 下的 26 个脚本，其中 `V2`、`V4`、`V11`、`V24` 写入演示数据（分类、套餐、门店、未来 7 天号源、优惠券、检查组与套餐的关联），`V21` 写入 28 个权限点与 `operator` 角色，`V25` 确保 `super_admin` 角色存在并挂在 `admin` 上，`V26` 给 `app_exam_record` 加乐观锁版本号。管理端管理员账号在空库首次启动时由 `AdminAccountInitializer` 用 BCrypt 生成。

> **如果 MIS 登录成功但侧边栏空空、随便点哪都提示「没有该操作权限」**，先看 `sys_user_role` 里 `admin` 有没有行。这个库大概率是「先有 admin 账号、后加 RBAC」：`AdminAccountInitializer` 只在 `sys_user` 为空时建角色，账号已存在就直接 return，`super_admin` 从来没被创建；而 V21 的兜底挂接用 `JOIN sys_role ON role_code='super_admin'`，角色不存在时命中 0 行——管理员被自己的权限系统锁在门外。`V25` 专门修这一种现状（建角色 + 授权 + 挂接，三步幂等）。手工救急可以先执行一次 `V25` 的 SQL，权限快照缓存 60 秒后自愈，重新登录即可。

> `V11` 原本按 group id 4/5/6 关联套餐，而种子里的检查组是 1/2/3，导致这条关联从来没生效过（套餐详情没有检查项、报告生成报「未配置检查项目」）。`V24` 改成按 `group.code` 关联并在关联表为空时补齐，历史库不受影响。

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
| 单元测试 | 163 | 纯 Mockito 不启 Spring，毫秒级；覆盖下单（含并发幂等冲突）、定价规则链、支付、预约、退款、套餐结构、报告生成、报告状态映射、报告录入与并发覆盖拒绝、异常判定、xlsx 导出（读回校验）、操作日志脱敏与切面、接口限流、登录防爆破、权限点判定与接口级鉴权、内置账号角色引导 |
| 并发集成测试 | 4 | 跑在真实 MySQL 上，验证号源不超卖（SQL 直扣 + Redis 预扣两条路径）、还号不减成负数、订单状态 CAS 只有一个赢家 |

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
- **没有真实检验数据源**：不接 LIS / 检验设备，检查结果由医生在「报告录入」页手工填写。系统不会自己生成结果值 —— 早期按参考范围随机造数的 `ReportValueFactory` 已停用并保留为反例
- 报告交付形态只有 xlsx：PDF 原件上传 / 下载已下线（系统内不再有第二条报告链路）。需要 PDF 时由使用者把 xlsx 另存，POI 直转 PDF 要打包中文字体，没做
- `app_report` 的 `file_path / file_name / file_size / uploaded_by / uploaded_time / status` 是 PDF 时代的遗留列，保留不删（老数据不动，删列不可逆），代码已不再读写；确认无用后可自行 `ALTER TABLE` 收掉
- 权限只到「域 + 读/写」两级：`admin:package:write` 能改套餐表的所有字段，没有字段级或数据范围（`sys_role.data_scope` 有列，但查询没按门店过滤）
- 角色没有独立管理页：`sys_role` 只有 `super_admin` 与 `operator` 两条种子，员工在「员工管理」里按角色名填（逗号分隔），角色本身要加得走 SQL
- **新建员工时输入的密码不生效**：后端统一用默认初始密码（与 `AdminAccountInitializer` 一致），员工首次登录后自行修改。请求体里的 `password` 会被操作日志脱敏，但不会写进 `sys_user`
- 操作日志只进库、没有归档与清理任务：长期运行需要按 `create_time` 定期归档（表已建 `idx_oper_title` / `idx_oper_time`）
- 接口限流是固定窗口，存在边界效应（窗口首尾各打满一次配额），对本项目量级够用；Redis 不可用时按 fail-open 放行
- **报告录入的并发保护是「拒绝」，不是「合并」**：两位医生同时保存同一份报告时，后提交的那位会整单失败并收到「报告已被他人修改，请刷新后重新录入」。数据不会丢（事务回滚得很干净），但他刚填的那一屏要重来。做字段级合并需要按 `item_id` 逐行比对版本，复杂度和出错面都大得多，当前分工（一人一份报告）下不值得
- 健康检查只覆盖 MySQL 与 Redis：SMTP、支付宝可达性都不参与判定（故意如此，见「健康检查」）
- 优惠券只支持满减（`type=1`），折扣类需求由定价规则承担
- 管理端修改套餐结构时，会为该套餐整体重建专属检查组，不做增量 diff
- **没做过压测**：并发测试验证的是「不出错」（不超卖、不重复），不是吞吐量，没有 QPS / P99 这类性能数据
- 集成测试只有并发相关的 4 个用例，下单 / 支付 / 退款链路仍靠单测 + 手工回归

---

## License

MIT
