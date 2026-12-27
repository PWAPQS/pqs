# 详细设计

## 1. 设计目标与总体架构

系统是一个单进程、本机部署的 Java 11 命令行 Web 应用。设计优先级为：可运行、易讲解、安全边界清楚、数据归属正确、测试可重复。整体采用分层结构，入口、Web、业务、持久化、数据库互相隔离：

```mermaid
flowchart TB
    Browser["浏览器（原生 HTML/CSS/少量 JS）"]
    subgraph Entry["入口与配置"]
        Run["run.sh（下载依赖 / javac --release 11 / 启动）"]
        Main["clinic.Main（组合根）"]
        Config["clinic.config.AppConfig（参数与环境变量）"]
    end
    subgraph Web["Web 层 clinic.web"]
        Server["WebServer（HttpServer 路由、会话、角色前缀、CSRF、PRG）"]
        Forms["FormParser（查询串/表单/Cookie/大小限制）"]
        Views["AuthViews / AdminViews / DoctorViews / Html（转义与页面）"]
        Assets["/assets/app.css、/assets/app.js"]
    end
    subgraph Biz["业务层 clinic.service"]
        AuthS["AuthService"]
        DocS["DoctorService"]
        MedS["MedicineService"]
        PatS["PatientService"]
        RecS["MedicalRecordService"]
        Val["Validators（字段校验）"]
    end
    subgraph Persist["持久层 clinic.db + clinic.repo"]
        DB["Database（连接、事务、PRAGMA）"]
        Init["SchemaInitializer（建表与种子）"]
        Repos["Account / Doctor / Medicine / Patient / MedicalRecord Repository"]
        Sec["PasswordHasher / SessionManager"]
    end
    SQLite[("SQLite 文件 data/clinic.db 或 --db 指定路径")]
    Browser -->|HTTP 127.0.0.1| Server
    Run --> Main
    Main --> Config
    Main --> Server
    Main --> DB
    Server --> Forms
    Server --> Views
    Server --> AuthS
    Server --> DocS
    Server --> MedS
    Server --> PatS
    Server --> RecS
    Server -.-> SessionMgr["SessionManager（内存会话）"]
    AuthS --> PasswordHasher["PasswordHasher（PBKDF2）"]
    AuthS --> Repos
    DocS --> Repos
    MedS --> Repos
    PatS --> Repos
    RecS --> Repos
    DocS --> Val
    MedS --> Val
    PatS --> Val
    RecS --> Val
    Repos --> DB
    Init --> DB
    DB --> SQLite
    Server --> Sec
```

运行期请求链路：`run.sh` 编译并 `exec java ... clinic.Main`；`Main` 创建 `Database` 并初始化，再装配 Repository、Service、`SessionManager` 与 `WebServer`；`WebServer` 在 `127.0.0.1:port` 接收请求，按顺序处理安全响应头、静态/健康检查、会话加载、账号数据库复核、登录/退出、角色前缀鉴权、CSRF 校验、路由处理、HTML 渲染与 PRG 重定向。

## 2. 模块与源码入口

| 模块 | 主要文件 | 职责 |
| --- | --- | --- |
| 启动入口 | `run.sh`、`src/main/java/clinic/Main.java`、`config/AppConfig.java` | 依赖下载/校验、编译、参数解析、依赖装配、启动与优雅关闭、启动信息 |
| 数据库基础 | `db/Database.java`、`db/SchemaInitializer.java`、`db/DataAccessException.java` | 每次连接设置 `foreign_keys=ON`、`busy_timeout=5000`；WAL；事务包装；5 张表 DDL、索引、首次种子数据与初始化标记 |
| 持久层 | `repo/AccountRepository.java`、`DoctorRepository.java`、`MedicineRepository.java`、`PatientRepository.java`、`MedicalRecordRepository.java`、`util/SqlLike.java`、`util/SqlErrors.java` | 全部参数化 SQL；归属过滤；事务内的 CRUD；LIKE 转义；唯一约束/外键错误识别 |
| 业务层 | `service/AuthService.java`、`DoctorService.java`、`MedicineService.java`、`PatientService.java`、`MedicalRecordService.java`、`Validators.java` 及异常类 | 字段校验、业务规则、角色身份到归属的转换、事务一致性、404/422/业务错误 |
| 安全组件 | `security/PasswordHasher.java`、`Session.java`、`SessionManager.java` | PBKDF2 哈希与校验；匿名/认证会话、CSRF 令牌、有效期、Flash、按账号批量失效 |
| Web 路由 | `web/WebServer.java`、`FormParser.java`、`RequestContext.java`、`HttpException.java` | 路由分发、会话 Cookie、登录/退出、角色与 CSRF 校验、PRG、错误页、资源文件服务 |
| Web 视图 | `web/Html.java`、`AuthViews.java`、`AdminViews.java`、`DoctorViews.java` | 统一 HTML 转义、登录页、管理端/医生端列表与表单、字段错误、提示、空状态、确认属性 |
| 前端资源 | `src/main/resources/static/app.css`、`app.js` | 响应式布局、移动端卡片式表格、表单与按钮样式；敏感操作确认 |
| 模型 | `model/Account.java`、`AuthUser.java`、`Doctor.java`、`Medicine.java`、`Patient.java`、`MedicalRecord.java` | 只读数据载体 |
| 测试 | `src/test/java/clinic/DbChecks.java`、`scripts/test.sh` | 数据库/约束自检；调真实 HTTP 的端到端验收 |

## 3. 路由与权限

### 3.1 路由表

| 方法 | 路径 | 角色 | 处理 |
| --- | --- | --- | --- |
| GET | `/health` | 公开 | 返回 `ok` |
| GET | `/assets/app.css`、`/assets/app.js` | 公开 | 提供静态资源（带缓存头） |
| GET/POST | `/login` | 公开 | GET 生成匿名会话与 CSRF；POST 校验 CSRF 与凭据，成功后轮换会话 |
| POST | `/logout` | 已登录 | 校验 CSRF，销毁会话并设置新的匿名会话 |
| GET | `/` | 已登录 | 按角色跳转首页 |
| GET | `/admin/doctors` | 管理员 | 医生列表与 `?q=` 检索 |
| GET/POST | `/admin/doctors/new` | 管理员 | 新增医生表单 / 创建账号+档案 |
| GET/POST | `/admin/doctors/{id}/edit` | 管理员 | 编辑医生表单 / 更新账号+档案 |
| POST | `/admin/doctors/{id}/toggle-active` | 管理员 | 停用/启用医生；停用时清理该账号会话 |
| POST | `/admin/doctors/{id}/delete` | 管理员 | 无客户时删除医生及账号 |
| GET | `/admin/medicines` | 管理员 | 药品列表与检索 |
| GET/POST | `/admin/medicines/new` | 管理员 | 新增药品 |
| GET/POST | `/admin/medicines/{id}/edit` | 管理员 | 编辑药品 |
| POST | `/admin/medicines/{id}/delete` | 管理员 | 删除药品 |
| GET | `/doctor/patients` | 医生 | 归属当前医生的客户列表与检索 |
| GET/POST | `/doctor/patients/new` | 医生 | 新增客户（归属自动取当前医生） |
| GET/POST | `/doctor/patients/{id}/edit` | 医生 | 编辑归属自己的客户 |
| POST | `/doctor/patients/{id}/delete` | 医生 | 删除归属自己的客户（有病历则拒绝） |
| GET | `/doctor/records` | 医生 | 归属当前医生的病历列表与检索 |
| GET/POST | `/doctor/records/new` | 医生 | 新增病历（校验客户归属与有效状态） |
| GET/POST | `/doctor/records/{id}/edit` | 医生 | 编辑归属自己的病历（校验客户归属与有效状态） |
| POST | `/doctor/records/{id}/delete` | 医生 | 删除归属自己的病历 |

### 3.2 统一鉴权顺序

```text
dispatch(exchange):
  path = rawPath; method = method
  if path == /health or path startsWith /assets/: 公开处理并返回
  query = FormParser.query()
  session = sessions.getValid(cookie CLINIC_SESSION)
  if session 已认证:
      user = authService.loadActiveUser(session.accountId)   # 每请求查库复核 active/角色/档案
      if user 为空: sessions.invalidate(session); session = null; staleAuth = true
  if path == /login: handleLogin()
  if path == /: 已登录按角色跳转；未登录 redirectLogin()
  if path == /logout: 仅 POST + 已登录 + CSRF
  if path startsWith /admin/:
      未登录 -> /login；role != ADMIN -> 403；合法后校验 POST CSRF -> handleAdmin()
  if path startsWith /doctor/:
      未登录 -> /login；role != DOCTOR 或 doctorId 为空 -> 403；合法后校验 POST CSRF -> handleDoctor()
  其它 -> 404
```

说明：角色前缀检查在路径细分之前完成，因此医生访问任意 `/admin/...` 路径（包括不存在的子路径）都先返回 403；`/doctor/...` 对管理员同理。POST 的 CSRF 校验在 JSON/HTML 处理前进行；未登录的 POST 先被重定向到登录页，不执行任何写操作。

## 4. 数据库设计

### 4.1 SQLite 连接与运行配置

- JDBC URL：`jdbc:sqlite:<绝对路径>`；数据库文件由 `--db` / `CLINIC_DB` 指定，默认 `data/clinic.db`。
- 每个连接打开后执行：`PRAGMA foreign_keys = ON`、`PRAGMA busy_timeout = 5000`。
- 初始化时执行：`PRAGMA journal_mode = WAL`、`PRAGMA synchronous = NORMAL`、`PRAGMA user_version = 1`（仅在首次种子事务中写入）。
- 写操作通过 `Database.inTransaction` 统一 `setAutoCommit(false)` → 提交/回滚；SQL 异常包装为 `DataAccessException`，业务异常原样传播并触发回滚。
- 时间戳使用 SQLite `CURRENT_TIMESTAMP` 文本；业务日期按 `YYYY-MM-DD` 文本保存，服务端用 `LocalDate` 严格解析，不依赖 SQLite 日期函数。

### 4.2 E-R 图（Mermaid）

```mermaid
erDiagram
    ACCOUNTS ||--o| DOCTORS : "account_id 1:1（医生账号）"
    DOCTORS ||--o{ PATIENTS : "doctor_id 1:N（客户归属）"
    PATIENTS ||--o{ MEDICAL_RECORDS : "patient_id 1:N（复合外键带 doctor_id）"
    DOCTORS ||--o{ MEDICAL_RECORDS : "医生归属（由复合外键间接强制）"

    ACCOUNTS {
        INTEGER id PK
        TEXT username "UNIQUE, COLLATE NOCASE"
        TEXT password_hash "PBKDF2"
        TEXT role "CHECK: ADMIN / DOCTOR"
        INTEGER active "CHECK: 0 / 1"
        TEXT created_at
        TEXT updated_at
    }
    DOCTORS {
        INTEGER id PK
        INTEGER account_id FK "UNIQUE, REFERENCES accounts(id) ON DELETE CASCADE"
        TEXT name
        TEXT gender "CHECK: 男 / 女 / 其他"
        TEXT title
        TEXT phone
        TEXT specialty
        TEXT created_at
        TEXT updated_at
    }
    MEDICINES {
        INTEGER id PK
        TEXT name "UNIQUE(name, specification)"
        TEXT category
        TEXT specification
        TEXT unit
        INTEGER stock "CHECK: 0..999999"
        INTEGER price_cents "CHECK: 0..9999999"
        TEXT manufacturer
        TEXT created_at
        TEXT updated_at
    }
    PATIENTS {
        INTEGER id PK
        INTEGER doctor_id FK "REFERENCES doctors(id) ON DELETE RESTRICT"
        TEXT name
        TEXT gender "CHECK: 男 / 女 / 其他"
        TEXT birth_date "YYYY-MM-DD"
        TEXT phone
        TEXT address
        INTEGER active "CHECK: 0 / 1"
        TEXT created_at
        TEXT updated_at
    }
    MEDICAL_RECORDS {
        INTEGER id PK
        INTEGER patient_id FK "复合外键(patient_id, doctor_id)"
        INTEGER doctor_id FK "复合外键 -> patients(id, doctor_id)"
        TEXT visit_date "YYYY-MM-DD"
        TEXT chief_complaint
        TEXT diagnosis
        TEXT prescription
        TEXT notes
        TEXT created_at
        TEXT updated_at
    }
```

说明：管理员账号只存在于 `accounts`（`role='ADMIN'`，无 `doctors` 行）；医生账号必须有一条 `doctors` 档案（`doctors.account_id` 唯一）。`medical_records` 没有单独的 `doctor_id → doctors(id)` 外键，而是通过复合外键 `(patient_id, doctor_id) → patients(id, doctor_id)` 同时约束患者归属与医生归属；由于 `patients.doctor_id` 又引用 `doctors(id)`，医生归属可传递保证，`doctor_id` 也不可能指向不存在的医生。

### 4.3 关系模式与约束

```text
accounts(id, username, password_hash, role, active, created_at, updated_at)
  PK (id)
  UNIQUE (username)  -- 列为 COLLATE NOCASE，唯一约束不区分大小写
  CHECK (role IN ('ADMIN','DOCTOR'))
  CHECK (active IN (0,1))

doctors(id, account_id, name, gender, title, phone, specialty, created_at, updated_at)
  PK (id)
  UNIQUE (account_id)
  FK (account_id) REFERENCES accounts(id) ON DELETE CASCADE
  CHECK (gender IN ('男','女','其他'))

medicines(id, name, category, specification, unit, stock, price_cents, manufacturer, created_at, updated_at)
  PK (id)
  UNIQUE (name, specification)
  CHECK (stock BETWEEN 0 AND 999999)
  CHECK (price_cents BETWEEN 0 AND 9999999)

patients(id, doctor_id, name, gender, birth_date, phone, address, active, created_at, updated_at)
  PK (id)
  UNIQUE (id, doctor_id)          -- 作为病历复合外键的父键；SQLite 要求显式唯一约束
  FK (doctor_id) REFERENCES doctors(id) ON DELETE RESTRICT
  CHECK (gender IN ('男','女','其他'))
  CHECK (active IN (0,1))

medical_records(id, patient_id, doctor_id, visit_date, chief_complaint, diagnosis, prescription, notes, created_at, updated_at)
  PK (id)
  FK (patient_id, doctor_id) REFERENCES patients(id, doctor_id) ON DELETE RESTRICT
```

约束行为：

| 操作 | 数据库与业务表现 |
| --- | --- |
| 删除仍有病历的客户 | `patients → medical_records` 的 `ON DELETE RESTRICT` 拒绝；业务层先查 `COUNT(*)` 并返回中文提示 |
| 删除仍有客户的医生 | `patients.doctor_id` 的 `ON DELETE RESTRICT` 拒绝；业务层先查客户数并提示改为停用 |
| 删除医生（无客户） | 事务中先删 `doctors`，再删 `accounts`；`doctors.account_id` 还有 `ON DELETE CASCADE` 兜底 |
| 删除病历 | `medical_records` 无子表引用，可直接删除 |
| 删除药品 | 无外键引用，可直接删除 |
| 跨医生错配写入病历 | 复合外键拒绝；应用层先校验客户 `doctor_id = 当前医生` |
| 重复账号（含大小写变体） | `accounts.username` 的 `COLLATE NOCASE UNIQUE` 拒绝 |
| 同名同规格药品 | `medicines(name, specification)` 唯一约束拒绝 |

### 4.4 规范化分析

- **第一范式（1NF）**：所有字段均为原子值；地址、处方、医嘱作为整段文本保存，不存在多值嵌套。
- **第二范式（2NF）**：各表主键为单列 `id`（或满足候选键性质），非主属性完全函数依赖于主键；没有仅依赖复合键一部分的非主属性。
- **第三范式（3NF）**：
  - `accounts` 与 `doctors` 拆分为登录凭据和医生档案，避免把账号状态、密码与姓名/职称混在一张表中造成冗余与空值；`doctors.account_id` 是外键且唯一，`doctors` 中非主属性不传递依赖。
  - `patients` 只引用 `doctors.id`，不冗余医生姓名/职称；药品独立成表。
  - `medical_records` 中保留了 `doctor_id`，而它在语义上可由 `patient_id` 经 `patients.doctor_id` 函数决定。严格按 3NF 可去掉该列；本项目**有意保留受约束的冗余列**，原因是：① 可以声明复合外键 `(patient_id, doctor_id) → patients(id, doctor_id)`，让“病历医生 = 患者归属医生”成为数据库级不变量；② 按医生过滤、建立 `(doctor_id, visit_date)` 索引更直接；③ 系统不提供修改患者归属医生的功能，`patients.doctor_id` 写入后不变，消除了该冗余可能带来的更新异常。这是为强化数据归属一致性而做的受控反规范化取舍，测试 `DbChecks` 专门验证了复合外键会拒绝错配写入。
- 未采用更高的 BCNF/4NF 拆表：当前业务字段之间不存在其他非平凡多值依赖，进一步拆分只会增加演示复杂度。

### 4.5 起主要作用的索引

| 索引 | 类型/来源 | 服务的查询与约束 |
| --- | --- | --- |
| `sqlite_autoindex_accounts_1`（`username`） | UNIQUE 自动索引，`COLLATE NOCASE` | 登录按账号查找；新增/编辑医生时重复账号预检；数据库层唯一性保证 |
| `sqlite_autoindex_doctors_1`（`account_id`） | UNIQUE 自动索引 | 账号与档案 1:1 连接、唯一性保证 |
| `sqlite_autoindex_medicines_1`（`name, specification`） | UNIQUE 自动索引 | 同名同规格重复校验与唯一性保证 |
| `idx_medicines_name` | 显式索引 | 药品名称前缀/范围检索；小数据量时优化器可能选择扫描，但为数据增长保留 |
| `sqlite_autoindex_patients_1`（`id, doctor_id`） | UNIQUE 自动索引 | 复合外键父键；支持按 `(id, doctor_id)` 定位归属客户；防止跨医生挂接病历 |
| `idx_patients_doctor_id` | 显式索引 | 医生客户列表、医生名下客户数统计、医生删除前计数 |
| `idx_patients_doctor_active` | 显式索引 | 病历表单客户下拉：`WHERE doctor_id=? AND active=1` |
| `idx_records_doctor_visit` | 显式索引 | 医生病历列表按 `doctor_id` 过滤并按 `visit_date` 倒序排列 |
| `idx_records_patient_id` | 显式索引 | 删除客户前统计病历数、外键 RESTRICT 检查、按患者关联 |

SQLite 的内部表 `sqlite_sequence` 由 `AUTOINCREMENT` 自动创建，不属于业务表，也不计入“5 张表”的验收口径。

### 4.6 种子数据与首次初始化

- 种子写入 `SchemaInitializer.seed(...)`：1 个管理员、10 个医生（每个医生先创建账号再创建档案）、12 种药品、13 位客户（其中 1 位停用）、10 份病历。
- 管理员账号 `admin / Admin@12345`；10 个医生账号 `doctor1`–`doctor10 / Doctor@12345`；每个账号独立 PBKDF2 盐。
- 病历分布：医生 1（张伟）2 份、医生 2（李娜）2 份、医生 3–8 各 1 份；医生 9、10 有客户但无种子病历，医生 10 另有一个停用客户用于有效状态演示。
- 初始化标记使用 SQLite 内置 `PRAGMA user_version`（初始 0；种子完成后设为 1），不额外创建元数据表，保证业务表恰好 5 张。重复启动时 `isSeeded` 为真，直接跳过种子，用户后续的新增、修改、删除都被保留。

```mermaid
flowchart TD
    A["启动：Database.initialize()"] --> B["加载 sqlite-jdbc 驱动，创建父目录"]
    B --> C["连接：PRAGMA foreign_keys=ON, busy_timeout=5000"]
    C --> D["PRAGMA journal_mode=WAL, synchronous=NORMAL"]
    D --> E["SchemaInitializer.initialize：BEGIN（autoCommit=false）"]
    E --> F["执行 5 张表与索引的 CREATE IF NOT EXISTS"]
    F --> G{"PRAGMA user_version >= 1 ?"}
    G -- "是（非首次）" --> J["COMMIT，跳过种子"]
    G -- "否（首次）" --> H["写入全部种子数据（账号密码逐个 PBKDF2 哈希）"]
    H --> I["PRAGMA user_version = 1"]
    I --> J
    G -- "任何 SQL/运行时异常" --> K["ROLLBACK（建表与种子一起回滚）"]
```

## 5. 关键流程与伪代码

### 5.1 登录与会话轮换

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant W as WebServer
    participant S as SessionManager
    participant A as AuthService
    participant DB as SQLite
    B->>W: GET /login
    W->>S: createAnonymous()（32 字节随机 ID + 独立 CSRF）
    W-->>B: 200 登录页 + Set-Cookie: HttpOnly; SameSite=Lax; Max-Age=...
    B->>W: POST /login（_csrf, username, password）
    W->>W: 取匿名会话，校验 _csrf（MessageDigest.isEqual）
    W->>A: login(username, password)
    A->>DB: 按 username 查账号（COLLATE NOCASE）
    A->>A: PBKDF2 校验哈希；再检查 active
    A-->>W: AuthUser（ADMIN 或 DOCTOR + doctorId）
    W->>S: invalidate(旧匿名会话)；createAuthenticated(accountId)（新 ID + 新 CSRF）
    W-->>B: 303 /admin/doctors 或 /doctor/patients + 新 Cookie + Flash
```

伪代码：

```text
POST /login:
  form = readForm(limit 64 KiB)
  if !csrfValid(ctx.session, form._csrf): return 403
  user = authService.login(form.username, form.password)
  sessions.invalidate(ctx.session.id)                # 防会话固定
  fresh = sessions.createAuthenticated(user.accountId)
  fresh.flash("success", "登录成功，欢迎 " + user.displayName + ...)
  setCookie(fresh.id, HttpOnly; SameSite=Lax; Max-Age=ttl)
  return 303 Location user.homePath()

AuthService.login(username, password):
  username = trim(username).toLowerCase()
  account = accounts.findByUsername(username)
  if account == null or !PasswordHasher.verify(password, account.passwordHash): throw "账号或密码错误"
  if !account.active: throw "账号已停用，请联系管理员"
  if account.role == ADMIN: return AuthUser(accountId, username, ADMIN, null, "管理员")
  if account.role == DOCTOR and account.doctorId != null: return AuthUser(..., doctorId, doctorName)
  throw "账号配置异常，请联系管理员"
```

### 5.2 请求鉴权、会话复核与 CSRF

```text
handle(exchange):
  applySecurityHeaders(X-Content-Type-Options, X-Frame-Options, Referrer-Policy, CSP, Cache-Control)
  dispatch()
  catch HttpException -> 中文错误页
  catch Exception -> 日志 + 500 中文错误页

每次受保护请求:
  session = sessions.getValid(cookie)
  if session 存在且 accountId != null:
      user = authService.loadActiveUser(accountId)   # SELECT accounts JOIN doctors
      if user 不存在或 active=0 或角色/档案不合法:
          sessions.invalidate(session)
          session = null; staleAuth = true
  if user == null: 创建/复用匿名会话，Flash 提示，303 /login
  if path 前缀角色不匹配: 403 中文错误页
  if method == POST:
      form = FormParser.readForm(exchange)           # 上限 64 KiB
      if !csrfValid(session, form._csrf): 403 中文错误页
  routeHandler(...)                                  # service 再次基于 user.doctorId 限定归属
```

CSRF 校验：`MessageDigest.isEqual(session.csrfToken.getBytes(UTF_8), submitted.getBytes(UTF_8))`；令牌缺失、长度/内容不同或来自另一会话均不通过。退出登录也会销毁会话并换发匿名会话与 Flash。

### 5.3 病历新增/编辑的归属与有效状态校验

```mermaid
flowchart TD
    A["POST /doctor/records/new 或 /{id}/edit"] --> B["校验 CSRF；user 必须是 DOCTOR"]
    B --> C["Validators：patientId 正整数、visitDate 日期、主诉/诊断必填与长度、处方/医嘱长度"]
    C -->|有误| E["422 重新渲染表单：保留非密码原输入并转义"]
    C -->|通过| D["BEGIN 事务"]
    D --> F{"编辑时记录 id 是否归属当前 doctorId？"}
    F -- "否" --> G["404（记录不存在或不属于当前医生）"]
    F -- "是/新增" --> H["按 (patientId, doctorId) 查询 patients"]
    H --> I{"客户存在、归属当前医生且 active=1？"}
    I -- "否" --> J["ROLLBACK → ValidationException(patientId) → 422"]
    I -- "是" --> K{"visitDate >= 客户出生日期？"}
    K -- "否" --> J2["ROLLBACK → ValidationException(visitDate) → 422"]
    K -- "是" --> L["INSERT/UPDATE medical_records（patient_id, doctor_id=会话医生）"]
    L --> M["COMMIT → Flash 成功 → 303 列表"]
```

数据库复合外键 `(patient_id, doctor_id) REFERENCES patients(id, doctor_id)` 在 SQL 层再次保证即使业务层被绕过也不能写入跨医生错配记录。编辑时`doctor_id`始终等于会话医生，不能通过表单修改。

### 5.4 删除客户（有病历提示先删病历）

```text
PatientService.delete(doctorId, patientId):
  BEGIN
    p = patients.findByIdAndDoctor(patientId, doctorId)
    if p == null: throw NotFoundException -> 404
    count = medical_records.countByPatientId(patientId)
    if count > 0: throw BusinessException("该客户存在N份病历，请先删除相关病历后再删除客户")
    rows = patients.delete(patientId, doctorId)
    if rows != 1: throw NotFoundException
  COMMIT
  Web: catch BusinessException -> Flash(error) + 303 /doctor/patients
  数据库兜底：若并发插入病历，ON DELETE RESTRICT 使 DELETE 失败，Service 捕获外键错误并转为同一业务提示
```

### 5.5 停用医生与会话即时失效

```text
DoctorService.toggleActive(doctorId):
  BEGIN
    d = doctors.findById(doctorId) or NotFound
    newActive = !d.active
    accounts.setActive(d.accountId, newActive)
  COMMIT
  return ToggleResult(accountId=d.accountId, active=newActive, doctorName=d.name)

WebServer:
  if !result.active:
      sessions.invalidateAccount(result.accountId)   # 主动清理内存会话
      Flash("已停用医生“X”，该账号无法登录，已有会话已失效，业务记录保留")
  else:
      Flash("已启用医生“X”")
  # 纵深防御：即使未清理内存会话，下一请求 loadActiveUser 查询 accounts.active=0 也会失效
```

被停用医生的 `patients`、`medical_records`、`doctors`、`accounts` 行均保留（仅 `accounts.active=0`），重新启用即可恢复访问。

### 5.6 医生账号与档案的事务一致

```text
DoctorService.create(input):
  validate fields（用户名、密码、姓名、性别、职称、手机、专长）
  hash = PBKDF2(password)
  BEGIN
    检查 username 唯一
    accountId = accounts.insert(username, hash, role='DOCTOR', active=1)
    doctorId  = doctors.insert(accountId, profile...)
  COMMIT
  catch UNIQUE(accounts.username) -> ValidationException(username) -> 422

DoctorService.update(doctorId, input):
  validate fields（密码留空表示不改）
  newHash = 密码非空 ? PBKDF2(password) : null
  BEGIN
    existing = doctors.findById(doctorId) or NotFound
    检查 username 是否与其他账号冲突（排除 existing.accountId）
    accounts.updateUsername(existing.accountId, username)
    if newHash != null: accounts.updatePasswordHash(existing.accountId, newHash)
    doctors.update(doctorId, profile...)
  COMMIT
  # 任一步失败回滚，账号与档案保持一致

DoctorService.delete(doctorId):
  BEGIN
    d = doctors.findById or NotFound
    if patients.countByDoctor(doctorId) > 0: throw BusinessException("...不能删除；可改为停用...")
    doctors.delete(doctorId)
    accounts.deleteById(d.accountId)
  COMMIT
  Web: sessions.invalidateAccount(d.accountId)
```

## 6. 安全设计

| 威胁/要求 | 措施 | 代码位置 |
| --- | --- | --- |
| 密码泄露 | PBKDF2WithHmacSHA256，16 字节随机盐，120,000 次迭代，256 位派生密钥；格式 `pbkdf2_sha256$120000$Base64(salt)$Base64(hash)`；存储和校验使用 `MessageDigest.isEqual` 常量时间比较；解析格式/迭代次数做边界检查 | `security/PasswordHasher.java` |
| 密码明文/回显 | 不在日志、HTML、Flash 中输出密码；校验失败清空密码字段；数据库只存哈希 | `WebServer.safeDoctorValues`、`AuthViews` |
| SQL 注入 | 全部业务 SQL 使用 `PreparedStatement` 参数绑定；动态 SQL 仅拼接服务器常量列名/片段；`LIKE` 参数额外转义 `!` `%` `_` 并 `ESCAPE '!'` | `repo/*Repository.java`、`util/SqlLike.java` |
| XSS | 所有动态 HTML 文本/属性经 `Html.escape` 转义（`& < > " '`）；表单回显、Flash、错误列表、确认文案、检索词同样转义；不输出未转义用户内容 | `web/Html.java`、`*Views.java` |
| CSRF | 每个会话（含匿名登录会话）生成 32 字节随机会话绑定令牌；所有 POST 表单带隐藏 `_csrf`；服务端常量时间比较；缺失/错误/跨会话一律 403 | `SessionManager`、`WebServer.csrfValid`、各视图 |
| 会话固定 | 登录成功销毁旧匿名会话，生成全新会话 ID 与 CSRF 令牌；登录失败沿用当前匿名会话 | `WebServer.handleLogin` |
| 会话窃取/持久化 | 会话 Cookie：`Path=/; HttpOnly; SameSite=Lax; Max-Age=<ttl>`，随机 32 字节 Base64URL ID；默认 8 小时绝对过期；服务端保存到期时间并在每次读取时检查 | `SessionManager`、`WebServer.setSessionCookie` |
| 越权访问 | 菜单按角色显示仅作体验；所有 `/admin/*`、`/doctor/*` 请求在服务端校验角色；医生归属由 `session.accountId → doctors.account_id` 查询得到，不接收客户端 `doctor_id`；归属不匹配统一 404 | `WebServer.dispatch`、各 Service |
| 停用账号继续访问 | 每请求 `loadActiveUser` 查库复核 `accounts.active`、角色与医生档案；管理员停用/删除时同时 `invalidateAccount` 清理已有内存会话 | `AuthService`、`SessionManager.invalidateAccount` |
| 数据错配 | 业务层校验客户归属与有效状态；数据库复合外键 + `UNIQUE(id, doctor_id)` 作为不可绕过的防线 | `MedicalRecordService`、`SchemaInitializer` |
| 点击劫持/内容嗅探/脚本注入 | 安全响应头：`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: same-origin`、`Content-Security-Policy: default-src 'self'; style-src 'self'; script-src 'self'; img-src 'self' data:; form-action 'self'; frame-ancestors 'none'; base-uri 'none'`；无内联脚本/样式 | `WebServer.applySecurityHeaders` |
| 大请求/资源滥用 | 表单体上限 64 KiB，查询串上限 4096 字符；字段长度服务端限制；搜索关键词截断到 100 字符；线程池固定 8 线程 | `FormParser`、`Validators`、`WebServer.start` |
| 信息泄露 | 医生访问非本人资源返回统一 404；账号不存在与密码错误返回同一提示；错误页不输出堆栈；密码不写日志 | `WebServer`、`AuthService` |
| 缓存敏感页 | 动态 HTML 响应 `Cache-Control: no-store` | `WebServer.applySecurityHeaders` |

未启用项：本地 HTTP 演示未设置 `Secure` Cookie（否则浏览器不会在 `http://127.0.0.1` 回传）；生产部署应在前置 HTTPS 反向代理后追加 `Secure`，并考虑 HTTPS、HSTS、会话持久化/共享存储。

## 7. 输入校验与错误处理

- 业务校验由 `Validators` 完成字段级解析和规则检查，收集到 `LinkedHashMap<String,String>` 后抛出 `ValidationException`；Web 层捕获后重新渲染原表单（HTTP 422），保留已提交的非密码字段。
- 唯一性竞争由数据库约束兜底，Service 捕获 `UNIQUE` 错误并转换为对应字段的 `ValidationException`。
- 业务拒绝（删除有病历客户、删除有客户医生）抛出 `BusinessException`，Web 层转为 Flash 错误提示 + 303 返回列表，保证用户看到明确失败原因。
- 医生越权/不存在 → `NotFoundException` → 404 页面；未登录 → 303 登录页；角色不符 → 403；CSRF 失败 → 403；方法不符 → 405；请求格式/过大 → 400/413；未预期异常 → 500 中文错误页并记录服务端日志。
- 成功写操作统一 PRG：修改会话 Flash 后 303 重定向，GET 页面读取并清空 Flash，避免刷新重复提交。

| 状态码 | 典型场景 |
| --- | --- |
| 200 | 页面/列表/表单正常显示；`/health` |
| 303 | 登录/退出/新增/编辑/删除成功；未登录重定向；过期会话重定向；业务拒绝带 Flash 重定向 |
| 401 | 登录表单：账号或密码错误、账号停用、已删除医生登录 |
| 403 | 角色越权、CSRF 缺失/错误/跨会话、错误 HTTP 方法之外的拒绝 |
| 404 | 路径不存在；资源不存在/不属于当前医生；非数字 ID |
| 405 | 方法不被路由允许（如 GET 删除、GET 退出） |
| 413/400 | 请求体过大/查询串过长/编码格式无效 |
| 422 | 表单字段/业务校验失败（重新渲染表单并保留安全原输入） |
| 500 | 未预期异常（记录日志，返回中文提示） |

## 8. 前端设计

- 服务端渲染 HTML，共用 `Html.page` 布局：顶部品牌、按角色显示的导航、当前用户与退出表单、Flash 区域、主体 `main`、页脚说明、引入 `/assets/app.css` 与 `defer` 的 `/assets/app.js`。
- 列表页：标题/说明、主操作按钮、GET 检索表单、结果数提示、空状态或表格；表格外层 `.table-wrap` 支持横向滚动。窄屏（`max-width: 680px`）通过 CSS 将每行转为卡片并利用 `td[data-label]::before` 显示字段名，实现响应式列表。
- 表单页：字段标签、必填 `*` 与 `required`、`maxlength`/`min`/`max`/`type=date` 等辅助属性；顶部错误汇总 + 字段下方错误；取消/返回链接。所有值经转义回填。
- 敏感操作：删除、停用、启用表单项带 `data-confirm` 中文确认文案；`app.js` 监听 `submit`，用户取消则 `preventDefault()`。禁用 JS 时仍由服务端执行业务与 CSRF 校验，只是没有浏览器确认框。
- 未使用前端框架、构建工具、CDN 或内联脚本/样式，兼容严格 CSP。

## 9. 配置与部署

| 项 | 说明 |
| --- | --- |
| 默认监听 | `127.0.0.1:8080`（主机固定为回环地址，不对外暴露） |
| CLI | `bash run.sh [--port N] [--db PATH] [--session-seconds N] [--build-only] [--help]` |
| 环境变量 | `CLINIC_PORT`、`CLINIC_DB`、`CLINIC_SESSION_SECONDS`；`MAVEN_CENTRAL_BASE` 可改依赖镜像 |
| 默认数据库 | 项目根 `data/clinic.db`（忽略目录）；自定义相对路径相对启动时当前目录解析为绝对路径 |
| 编译 | `javac --release 11 -encoding UTF-8 -cp "$CP" -d build/classes @build/sources.txt` |
| 依赖 | `.deps/sqlite-jdbc-3.50.3.0.jar`、`.deps/slf4j-api-1.7.36.jar`，SHA-1 校验后使用 |
| 运行 | `java -Dfile.encoding=UTF-8 -cp "build/classes:$CP" clinic.Main <args>`；`run.sh` 使用 `exec` 传递信号 |
| 停止 | `Ctrl+C`（SIGINT/SIGTERM 触发 JVM shutdown hook，停止 HttpServer 与线程池） |

## 10. SQLite、MySQL、PostgreSQL 比较与取舍

本项目**只实现 SQLite**。以下比较用于说明课程演示的数据库选型取舍。

| 维度 | SQLite（本项目） | MySQL（如 8.x InnoDB） | PostgreSQL（如 16） |
| --- | --- | --- | --- |
| 部署方式 | 单文件数据库，零服务安装；JDBC 驱动随项目 `.deps/` 下载；`--db` 指定路径即可 | 需要安装/启动数据库服务、创建用户/库/权限、配置连接串与 JDBC 驱动；可容器化 | 需要安装/启动服务、初始化集群与账号；可容器化；配置与运维要求通常更高 |
| 并发模型 | 单写者：同一时刻一个连接可写；WAL 模式下读不阻塞写、写不阻塞读；`busy_timeout=5000` 让写等待而不是立刻失败；本项目每请求短连接 | InnoDB 行级锁 + MVCC，多连接并发写不同行；事务隔离级别可配；连接池是常规部署组成 | MVCC 行级并发，读写并发能力强；支持更丰富的事务隔离、锁与并发控制 |
| 类型/约束能力 | 动态类型 + 列亲和性；支持 FK、UNIQUE、CHECK、复合外键；`ALTER` 能力有限；`RETURNING` 视版本；无存储过程生态 | 常用 SQL 与 InnoDB 外键；类型丰富（JSON、ENUM、空间等）；存储过程/触发器成熟 | SQL 标准遵循度高；严格类型、丰富类型（JSONB、数组、范围等）、部分索引/表达式索引、`RETURNING` 等 |
| 运维/备份 | 复制文件或 SQLite 备份 API；备份简单；无用户/权限/网络层（本机单进程） | 备份、主从复制、监控、权限管理生态成熟 | 备份/PITR、流复制、监控、扩展生态强 |
| 适用场景 | 单机课程演示、小工具、嵌入式；验收可复制/删除单个文件、测试隔离简单 | 传统多用户 Web 应用、读多写多且需独立数据库服务 | 复杂查询、高并发写入、强一致与扩展性要求高的应用 |
| 本项目取舍 | 选择 SQLite：零全局依赖、首次启动自动建库/种子、临时数据库测试可重复、便于助教一键验收；并发上限对单机演示足够 | 不采用：要求额外服务安装与账号配置，超出“Java 11 + 本机演示”最小依赖目标 | 不采用：部署/运维成本更高，JDBC 方言与类型迁移对课程演示无增益 |

迁移到 MySQL/PostgreSQL 时需要处理：自增主键语法、`PRAGMA` 对应配置、`COLLATE NOCASE`/唯一大小写语义、日期/布尔类型、`ON UPDATE CURRENT_TIMESTAMP`、upsert/`last_insert_id`/`RETURNING` 以及连接池/事务隔离配置。本项目通过 Repository 隔离 SQL，迁移主要改动 `SchemaInitializer` 与各 Repository 的方言细节；但本次未实现、未测试其他数据库。

## 11. 测试与验证

- `bash scripts/test.sh`：先在 `.deps/` 检查/下载依赖并编译；编译 `src/test/java/clinic/DbChecks.java`；在 `build/clinic-test.XXXXXX` 下创建临时数据库；启动真实服务（随机空闲端口）执行 HTTP 端到端测试；随后重启服务验证持久化与会话过期。
- `DbChecks` 自检：外键开关、忙等待、5 张表、每表 ≥10、角色/档案关系、至少 2 个医生拥有病历、外键检查、复合外键 DDL、索引存在、密码哈希格式、跨医生写入/重复账号/重复药品/删除有病历患者约束、回滚后条数不变。
- 端到端覆盖：登录/退出/会话 Cookie/CSRF/角色越权/四个模块 CRUD 与检索/校验与回显/跨医生隔离/停用即时失效/有病历客户删除提示/重启持久化/种子幂等/服务端会话过期。
- 详细步骤、预期、实测结果及未执行项见 [testing.md](testing.md)。

## 12. 已知限制与后续演进

1. 会话仅存内存，进程重启后所有用户需重新登录；多实例部署需换成共享会话存储。
2. 单机 SQLite 写并发有限；高并发场景需迁移到 MySQL/PostgreSQL 并引入连接池与迁移工具（如 Flyway）。
3. 仅本地 HTTP 演示；生产需 HTTPS、`Secure` Cookie、HSTS、可选反向代理限流与审计日志。
4. 处方为文本字段，未与药品库存/价格做结构化关联或扣减；药品删除不影响既有病历文本。
5. 无患者转诊/更换归属医生功能；若未来允许转移患者，需要同步处理 `medical_records.doctor_id` 与复合外键的一致性（在事务中同步更新或改由患者归属推导）。
6. 未实现分页；当前演示数据量小，列表全量展示；数据增长后应为各列表增加 `LIMIT/OFFSET` 或键集分页。
7. 未实现管理员账号管理、审计日志、找回密码、验证码/登录限流与多因素认证；生产环境需补充。
