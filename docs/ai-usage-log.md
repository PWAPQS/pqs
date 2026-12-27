# AI 使用日志

> 本日志记录本次在 `/home/p/pqs` 实现“个人诊所管理系统”过程中实际使用的 AI 工具、输入摘要、AI 承担的工作及验证状态。日志由 AI 根据本次会话生成，可能存在遗漏；所有人工判断以学生本人补充为准。**“人工采纳与反思”部分留空，AI 未代填。**

- 记录日期：2026-12-27
- 工作区为 `/home/p/pqs`，原 Git 历史仅含初始 README。
- Codex（基于 GPT-6）阅读《软件课程设计任务书》的系统设计相关条款，整理开发要求，调度本机工具并复核实现。DeepSeek Harness 0.2.1-rc.2 使用 DeepSeek 官方 `deepseek-flash` 模型实现代码、文档和第一轮测试。
- 数据说明：仅使用虚构演示数据，未读取或写入真实患者/客户信息
- 提示词节选：“你由 Codex 调度，在当前 Git 工作区 /home/p/pqs 中实现一个可本机演示的中文‘个人诊所管理系统’（Java MIS）。”另附四个管理模块的权限与增删改查要求、Java 11 与 SQLite 技术约束、五表演示数据及验收步骤。DeepSeek 根据摘要实现系统。

## 1. 使用的工具清单

| 工具 | 本次用途 | 使用次数（概括） | 备注 |
| --- | --- | --- | --- |
| `create_goal` | 登记长期目标 | 1 | 用于跨轮次跟踪实现目标 |
| `todo_write` | 维护任务清单与进度 | 1（初始 7 项） | 展示阶段计划 |
| `bash` | 工作区/环境检查、Java 版本、依赖 SHA-1 查询、编译、后台启动服务、curl 冒烟、Python 只读核对临时库、端到端测试、依赖下载失败/重下验证、默认 8080 启动验证、帮助/CLI 参数验证、文档与 Git 状态检查 | 约 20 次 | 所有业务文件读写位于工作区内；测试库位于 `build/` 临时目录 |
| `read` | 读取初始 `README.md`、测试脚本相关片段 | 多次 | 用于遵循“编辑前先读取”与核对测试脚本 |
| `write` | 创建/覆盖源码、`run.sh`、`scripts/test.sh`、`.gitignore`、CSS/JS、测试辅助、README 与 docs | 约 40 余个文件 | 所有代码与文档均由 AI 写入 |
| `edit` | 修正 `SchemaInitializer`、`Main`、`WebServer`、`run.sh`、`scripts/test.sh`、`docs/testing.md` 的局部问题 | 约 20 次 | 详见第 3 节日志 |
| `job_output` | 读取后台冒烟服务启动日志 | 1 | 确认启动信息与 SLF4J 提示 |
| `job_kill` | 结束冒烟服务 | 1 | 切换到临时数据库测试前清理进程 |

**本次未使用的工具**：`web_search`、`web_fetch`、`subagent`、`subagent_fork`、`workflow`、`skill`、`interrupt_agent`、`send_message`、`list_agents`、`get_goal`、`update_goal`（截至本日志编写时）。依赖校验和通过 `bash` 调用 `curl` 访问 Maven Central 获得，未使用网页搜索。

## 2. AI 职责与验证状态总览

| 阶段 | 输入摘要 | AI 职责/产出 | 验证状态 |
| --- | --- | --- | --- |
| 需求理解与规划 | 用户需求及 Codex 摘录的任务书条款 | DeepSeek 拆分两种角色、四个管理模块、数据库表和验收用例 | 已落实到代码与文档 |
| 环境勘察 | `pwd`、`git status`、`java -version`、`javac -version`、`curl -I` Maven Central、端口检查、工具检查 | 确认 Java 11.0.33.1、原仓库仅 README/初始提交、Maven Central 可访问、8080 空闲、无全局 sqlite3 CLI（有 python3/curl/wget） | 已实测确认 |
| 依赖脚本 | Xerial sqlite-jdbc 3.50.3.0、slf4j-api 1.7.36 固定版本与 SHA-1 | 编写 `run.sh`：Maven Central 下载到 `.deps/`、SHA-1 校验、失败指引、镜像变量、`javac --release 11`、`--build-only/--help`、端口/数据库/会话配置 | 已实测：空 `.deps/` 正常下载并校验；错误镜像地址给出清晰指引且退出码 1；帮助与 `--session-seconds` 生效 |
| 数据库设计与实现 | 5 张业务表、主外键、复合外键、每表 ≥10 种子、事务初始化且重复启动不覆盖/不重复 | `Database`、`SchemaInitializer`、5 个 Repository、`DbChecks` | 已编译；`DbChecks` 首次与重启后各 35 项通过（共 70 项） |
| 安全与服务层 | 密码哈希、参数化 SQL、会话有效期/HttpOnly/SameSite、CSRF、角色校验、归属与有效状态校验 | `PasswordHasher`、`SessionManager`、`Validators`、各 Service、异常与 404/422 处理 | 已编译；HTTP 端到端测试覆盖并通过 |
| Web 与界面 | 中文表单、列表、必填提示、确认删除、响应式布局和空状态 | DeepSeek 实现页面与静态资源，Codex 执行 Firefox 浏览器验证 | 登录、角色菜单、窄屏病历列表和取消删除通过 |
| 自动化测试 | 临时数据库、四模块 CRUD、角色权限、医生间隔离、输入校验、停用、重启与过期 | DeepSeek 编写 `DbChecks.java` 和 `scripts/test.sh`，Codex 补充 HTTP 异常回归用例 | 426 项检查全部通过 |
| 文档 | 需求、设计、测试、AI 日志与 README 要求 | 编写 `README.md`、`docs/requirements.md`、`docs/detailed-design.md`、`docs/testing.md`、本日志 | 已写入；正确性由学生人工复核 |
| Git 交付 | 以前置 README 提交为基础 | DeepSeek 新增 `.gitignore`，由 Codex 负责 Git 交付 | 依赖、编译输出和演示数据库被 Git 忽略 |

## 3. 过程日志（关键交互与变更）

| 序号 | 工具/阶段 | 输入摘要 | AI 职责/处理 | 验证状态 |
| --- | --- | --- | --- | --- |
| 1 | `create_goal` + `todo_write` | 用户实现请求与验收摘要 | 明确目标、阶段清单（骨架/数据库/业务/Web/测试/文档/最终核验） | 目标与清单已建立 |
| 2 | `bash` + `read` | 初始目录、`README.md`、Java 版本、Maven 连通性 | 只在工作区落地代码；确定 5 表结构与固定依赖版本 | 环境事实已核对 |
| 3 | `bash` | 获取两个依赖的 `.sha1` | 将 SHA-1 固定进 `run.sh` 作为下载校验依据 | 与后续实际下载文件 `sha1sum` 一致 |
| 4 | `write` | 模型、安全、DB、Repository、Service、Web、CSS/JS、脚本源码 | 生成完整初始实现 | 第一次 `bash run.sh --build-only` 即通过 `--release 11` 编译 |
| 5 | `edit` | 代码复查发现：`requireMethod` 发送错误后仍继续执行；`Main` 传参需匹配 `WebServer` 构造器 | 将 `requireMethod` 改为返回布尔并让调用方提前返回；更新 `Main` 装配 | 编译通过；后续路由/越权测试通过 |
| 6 | `edit` | 复查发现额外元数据表 `app_meta` 可能让“每张表 ≥10 条”的口径产生歧义 | 改用 SQLite 内置 `PRAGMA user_version` 作为首次种子标记，业务表恰好 5 张（同时修正种子插入 `active` 的显式 0/1 赋值） | `DbChecks` 验证业务表恰为 5 张且 `user_version=1`；重启幂等测试通过 |
| 7 | `bash`（后台）+ `curl` + `job_output` + `job_kill` | 端口 18080、临时 DB `build/smoke/clinic.db` | 冒烟启动、健康检查、管理员/医生登录、查看列表与 404/403 | 冒烟通过；后台任务已停止 |
| 8 | `write` | 端到端验收脚本与 `DbChecks` | 编写 5 阶段测试（含临时库与清理、重启、过期） | 初次运行暴露的是**测试脚本问题**而非产品缺陷，见下条 |
| 9 | `edit` | 测试失败 1：HTTP 响应头 `Content-security-policy` 大小写与断言不一致 | 在测试脚本增加忽略大小写的响应头断言函数 | 重跑通过该断言 |
| 10 | `edit` | 测试失败 2：测试脚本引用 `.headers` 文件名漏了 `.html` | 修正两处文件名 | 重跑通过 |
| 11 | `edit` + `bash` | 补充验收覆盖：医生表单长度/密码/必填、密码重置、删除有客户医生、药品/客户/病历长度校验 | 扩充 `scripts/test.sh` 断言与测试用例 | 复跑后总计 422 项全部通过 |
| 12 | `bash` | 将 `.deps/` 暂时移走，模拟无依赖并对错误镜像运行；随后正常镜像运行 | 验证失败指引与全新下载/校验 | 失败退出码 1 + 清晰指引；随后下载成功、SHA-1 一致 |
| 13 | `edit` + `bash` | 优化 `run.sh` 下载输出并增加 wget 兜底；验证默认启动 | 将 curl 改为静默失败重试；默认无参数运行 | 默认启动实测监听 `127.0.0.1:8080` 并创建 `data/clinic.db`（11/10/12/13/10）；`--help` 与 `--session-seconds 2` 实测通过 |
| 14 | `edit` + `bash` | 增加 `KEEP_TEST_TMP=1` 以保留临时目录 | 在测试脚本实现该选项并同步文档 | 已复跑验证 |
| 15 | `write` | 需求、设计、测试、AI 日志、README | 记录架构、E-R、约束、规范化、索引、流程、数据库比较、测试实测与未执行项 | 文档已落地；待学生人工复核 |
| 16 | Codex 复核 | 检查超长查询与超限表单的错误反馈 | 复现请求连接被提前关闭的问题，改用当前 HTTP 请求的实际响应状态判断是否已响应，补充回归检查 | HTTP 400 和 413 均返回中文错误页，完整测试共通过 426 项检查 |

## 4. 验证状态与限制

- **已实际执行并通过的验证**包括 426 项自动检查、Java 11 编译、默认地址启动、帮助输出、会话有效期配置、依赖全新下载与校验，以及下载失败提示。
- Chrome、Safari、实体移动设备、无障碍审计、压力测试及数据库迁移测试尚待验证，详见 `docs/testing.md`。
- **AI 产出的性质**：代码、测试与文档为 AI 生成，AI 自测通过不等于人工验收通过；AI 未替学生填写“人工采纳与反思”。

## 5. 人工采纳与反思（由学生本人填写，AI 未代填）

> 以下栏目必须由学生本人根据实际核对、修改与学习体会填写。AI 不代写、不预填结论。

### 5.1 人工采纳结论

| 产出类别 | 是否采纳（是/部分/否） | 学生修改说明 | 学生签名/日期 |
| --- | --- | --- | --- |
| 数据库结构与种子数据（`db/`、`SchemaInitializer`） |  |  |  |
| 安全与会话（`security/`、CSRF、Cookie） |  |  |  |
| 业务规则与校验（`service/`） |  |  |  |
| Web 路由与界面（`web/`、`app.css`、`app.js`） |  |  |  |
| 测试脚本与测试结果（`scripts/test.sh`、`DbChecks`） |  |  |  |
| 文档（README 与 `docs/`） |  |  |  |

### 5.2 学生反思

- 我使用了哪些 AI 工具与提示词（可摘录）：
  - 待填写
- AI 输出中我实际理解并认可的部分：
  - 待填写
- 我发现的问题、自行修改或需要进一步改进的部分：
  - 待填写
- 我从本次实现中学到的关键知识（例如权限边界、复合外键、CSRF、测试隔离）：
  - 待填写
- 其他反思或建议：
  - 待填写
