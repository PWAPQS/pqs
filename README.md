# 个人诊所管理系统（Java 11 MIS）

一个可在本机直接演示的中文个人诊所管理系统：管理员维护医生与药品，医生维护归属自己的客户（患者）与病历（病例）。系统使用 **Java 11 + JDK 内置 `HttpServer` + JDBC + SQLite + 原生 HTML/CSS/少量 JS**，不依赖 Maven、Node 或前端框架。

> 所有演示姓名、手机号、地址、药品厂家和诊疗内容均为虚构数据，仅用于课程演示。服务默认只监听 `127.0.0.1`。

## 功能概览

| 角色 | 模块 | 能力 |
| --- | --- | --- |
| 管理员 | 医生管理 | 检索、新增、编辑档案与登录账号、重置密码、停用/启用、删除无客户医生；医生账号与档案事务一致 |
| 管理员 | 药品管理 | 检索、新增、编辑、删除；库存/价格/类别/规格校验 |
| 医生 | 客户管理（患者） | 仅查看和操作归属自己的客户；检索、新增、编辑、启用/停用、删除（有病历需先删病历） |
| 医生 | 病历管理（病例） | 仅查看和操作自己的病历；检索、新增、编辑、删除；只能选择归属自己且状态正常的客户 |
| 公共 | 登录与会话 | 按角色显示菜单；每条业务路由服务端校验登录与角色；CSRF、会话有效期、停用即时失效 |

安全实现包括：PBKDF2 密码哈希（JDK 标准算法）、参数化 SQL、统一 HTML 转义、带有效期与 `HttpOnly`/`SameSite=Lax` 的随机会话 Cookie、表单 CSRF 令牌、登录后轮换会话、每请求数据库复核账号状态、响应安全头（CSP、`X-Frame-Options` 等）。

## 快速开始

需要 Linux、JDK 11、Bash，以及用于首次下载依赖的 `curl` 或 `wget`。在仓库根目录运行：

```bash
bash run.sh
```

首次启动会：

1. 将固定版本依赖下载到项目内 `.deps/`（已存在且校验和匹配则直接使用）：
   - `org.xerial:sqlite-jdbc:3.50.3.0`
   - `org.slf4j:slf4j-api:1.7.36`
2. 使用 `javac --release 11` 编译到 `build/classes/`。
3. 在默认数据库 `data/clinic.db` 上事务初始化 5 张表与种子数据（仅首次写入），然后监听 `127.0.0.1:8080`。

启动后访问：<http://127.0.0.1:8080>

按 `Ctrl+C` 停止服务。启动时 stderr 出现 SLF4J 的 “Defaulting to no-operation (NOP) logger implementation” 属正常提示，不影响功能。

### 配置端口与数据库

```bash
# 命令行参数
bash run.sh --port 18080 --db "$PWD/build/demo.db"

# 或环境变量
CLINIC_PORT=18080 CLINIC_DB="$PWD/build/demo.db" bash run.sh

# 仅编译（不启动）
bash run.sh --build-only

# 查看帮助
bash run.sh --help
```

| 配置项 | 命令行 | 环境变量 | 默认值 |
| --- | --- | --- | --- |
| 监听端口 | `--port PORT` | `CLINIC_PORT` | `8080` |
| 数据库文件 | `--db PATH` | `CLINIC_DB` | 项目内 `data/clinic.db` |
| 会话有效期（秒） | `--session-seconds N` | `CLINIC_SESSION_SECONDS` | `28800`（8 小时，范围 1–2592000） |

`run.sh` 始终只绑定 `127.0.0.1`。如需重置默认演示数据库，停止服务后删除 `data/` 目录即可（不要提交数据库文件）。

### 依赖下载失败时

`run.sh` 会校验两个 JAR 的 SHA-1；下载失败会给出下载地址、目标路径和校验和。可检查网络后重试，或手动下载到 `.deps/`：

- `https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.50.3.0/sqlite-jdbc-3.50.3.0.jar`
  - SHA-1：`220f0cdfe9c5b97926a417fa11848ce8817d2135`
- `https://repo1.maven.org/maven2/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar`
  - SHA-1：`6c62681a2f655b49963a5983b8b0950a6120ae14`

也可指定镜像根地址：

```bash
MAVEN_CENTRAL_BASE=https://repo.maven.apache.org/maven2 bash run.sh
```

## 演示账号

| 角色 | 账号 | 密码 | 说明 |
| --- | --- | --- | --- |
| 管理员 | `admin` | `Admin@12345` | 管理医生与药品 |
| 医生 | `doctor1` ~ `doctor10` | `Doctor@12345` | 登录后仅可见本人客户与病历 |

建议演示路线：

1. `admin` 登录：查看医生管理（10 位医生）和药品管理（12 种药品），新增/检索/编辑/删除、停用/启用医生。
2. `doctor1`（张伟，全科）登录：可见客户王芳、李小明及各自的病历；新增/编辑/删除客户与病历；尝试删除有病历的客户会提示先删除病历。
3. `doctor2`（李娜，内科）登录：可见赵敏、孙浩及病历，用来演示医生间数据隔离（doctor1 访问 doctor2 的资源均返回 404）。
4. 管理员停用 `doctor2`：已有会话立即失效、无法重新登录；重新启用后原有客户与病历仍保留。
5. `doctor10`（郑浩，心理科）：名下“测试停用客户”展示停用状态；停用客户不能被新增或改选到病历。

种子数据规模：`accounts` 11 条（1 管理员 + 10 医生）、`doctors` 10 条、`medicines` 12 条、`patients` 13 条、`medical_records` 10 条。医生 1、2 各有多名患者与病历，医生 3–8 也各有病历，至少 2 个医生可用于隔离演示。

## 运行测试

测试使用 `build/` 下的**临时目录与临时 SQLite 数据库**，不读写默认的 `data/clinic.db`；成功结束后自动清理，失败时保留目录和日志并打印路径。

```bash
bash scripts/test.sh
```

测试内容（详细步骤、预期与实测结果见 [docs/testing.md](docs/testing.md)）：

- 数据库结构、5 张业务表行数、种子账号、复合外键、唯一约束、索引、外键开关、密码哈希（`DbChecks` 35 项）。
- 管理员/医生四个模块的新增、检索、编辑、删除；重复账号、必填、长度、数值、日期、手机号等校验与原输入保留。
- 角色越权（403）、跨医生读写（404/422）、停用医生后旧会话失效与禁止登录、有病历客户删除提示。
- 缺失/跨会话 CSRF 令牌（403）、XSS 输出转义、SQL 注入式检索/登录不生效。
- 重启后数据保留、种子不重复不覆盖；会话过期由服务端强制拒绝。

本机在 2026-12-27 使用 Java 11 执行 `scripts/test.sh`，**426 项断言全部通过**。

## 目录结构

```text
.
├── run.sh                          # 下载依赖、javac --release 11 编译、启动入口
├── scripts/test.sh                 # 端到端验收脚本（临时数据库）
├── src/main/java/clinic/
│   ├── Main.java                   # 组合根：配置、依赖装配、启动/关闭
│   ├── config/AppConfig.java       # 参数与环境变量
│   ├── db/                         # SQLite 连接、事务、建表与种子初始化
│   ├── repo/                       # 参数化 SQL 持久层（5 个 Repository）
│   ├── service/                    # 业务规则、校验、异常（认证/医生/药品/客户/病历）
│   ├── security/                   # PBKDF2 密码哈希、内存会话管理器
│   ├── model/                      # 领域数据对象
│   ├── util/                       # LIKE 转义、SQL 错误识别
│   └── web/                        # HttpServer 路由、表单/会话/CSRF、HTML 视图
├── src/main/resources/static/      # app.css（响应式样式）、app.js（确认删除）
├── src/test/java/clinic/DbChecks.java
├── docs/                           # 需求、详细设计、测试、AI 使用日志
├── .deps/                          # 首次运行下载的依赖（忽略，不纳入 Git）
├── build/                          # 编译产物与临时测试目录（忽略）
└── data/                           # 默认 SQLite 数据库（忽略，不纳入 Git）
```

## 文档

- [docs/requirements.md](docs/requirements.md)：需求规约、角色权限、字段校验规则、验收对照。
- [docs/detailed-design.md](docs/detailed-design.md)：架构、模块、E-R 图、关系模型与约束、规范化、索引、流程图/伪代码、安全设计、SQLite/MySQL/PostgreSQL 比较、实现入口。
- [docs/testing.md](docs/testing.md)：测试环境、命令、操作步骤、预期与实测结果、未执行/未覆盖事项。
- [docs/ai-usage-log.md](docs/ai-usage-log.md)：本次 AI 使用的工具、输入摘要、AI 职责与验证状态；**人工采纳与反思栏留空，由学生本人填写**。

## 其他说明

- `.gitignore` 排除了 `.deps/`、`build/`、`data/`、`*.db` 等；依赖与数据库不纳入 Git。
- 会话保存在内存中，服务重启后需要重新登录；业务数据保存在 SQLite 文件中。
- 本项目只实现 SQLite；MySQL、PostgreSQL 仅在详细设计文档中比较。
- 数据库连接启用 `PRAGMA foreign_keys = ON` 与 `PRAGMA busy_timeout = 5000`，数据库使用 WAL 模式；适合单机演示，不等同于生产级高并发部署。
