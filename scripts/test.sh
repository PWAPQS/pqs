#!/usr/bin/env bash
# 端到端验收测试：使用项目内临时目录与临时 SQLite 数据库，不触碰 data/clinic.db。
set -euo pipefail

ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

SQLITE_JAR="$ROOT/.deps/sqlite-jdbc-3.50.3.0.jar"
SLF4J_JAR="$ROOT/.deps/slf4j-api-1.7.36.jar"
if [[ ! -f "$SQLITE_JAR" || ! -f "$SLF4J_JAR" ]]; then
  echo "[构建] 依赖缺失，先调用 run.sh --build-only 下载并编译 ..."
fi
bash "$ROOT/run.sh" --build-only >/dev/null

CP="$ROOT/build/classes:$SQLITE_JAR:$SLF4J_JAR"
TEST_CLASSES="$ROOT/build/test-classes"
rm -rf -- "$TEST_CLASSES"
mkdir -p "$TEST_CLASSES"
javac --release 11 -encoding UTF-8 -cp "$CP" -d "$TEST_CLASSES" "$ROOT/src/test/java/clinic/DbChecks.java"

free_port() {
  if command -v python3 >/dev/null 2>&1; then
    python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1]); s.close()'
  else
    echo $((18000 + RANDOM % 20000))
  fi
}

TEST_DIR="$(mktemp -d "$ROOT/build/clinic-test.XXXXXX")"
DB="$TEST_DIR/clinic.db"
PORT1="$(free_port)"
PORT2="$(free_port)"
while [[ "$PORT2" == "$PORT1" ]]; do PORT2="$(free_port)"; done
PID1=""
PID2=""
PASS=0
BASE=""

pass() {
  PASS=$((PASS + 1))
  printf '  [PASS] %s\n' "$1"
}

fail() {
  printf '  [FAIL] %s\n' "$1" >&2
  exit 1
}

cleanup() {
  local rc=$?
  trap - EXIT
  if [[ -n "$PID1" ]]; then kill "$PID1" 2>/dev/null || true; fi
  if [[ -n "$PID2" ]]; then kill "$PID2" 2>/dev/null || true; fi
  if [[ -n "$PID1" ]]; then wait "$PID1" 2>/dev/null || true; fi
  if [[ -n "$PID2" ]]; then wait "$PID2" 2>/dev/null || true; fi
  if [[ "$rc" -ne 0 ]]; then
    echo "测试失败，保留临时目录与日志：$TEST_DIR" >&2
    if [[ -f "$TEST_DIR/server1.log" ]]; then echo "--- server1.log ---" >&2; tail -n 40 "$TEST_DIR/server1.log" >&2; fi
    if [[ -f "$TEST_DIR/server2.log" ]]; then echo "--- server2.log ---" >&2; tail -n 40 "$TEST_DIR/server2.log" >&2; fi
  elif [[ "${KEEP_TEST_TMP:-0}" == "1" ]]; then
    echo "KEEP_TEST_TMP=1，保留临时目录：$TEST_DIR"
  else
    rm -rf -- "$TEST_DIR"
  fi
  exit "$rc"
}
trap cleanup EXIT

sleep 0.2

assert_eq() {
  if [[ "$1" == "$2" ]]; then pass "$3"; else fail "$3（期望 [$1]，实际 [$2]）"; fi
}

assert_status() {
  if [[ "$1" == "$2" ]]; then pass "$3"; else fail "$3（期望 HTTP $1，实际 $2）"; fi
}

assert_file_contains() {
  if grep -Fq -- "$2" "$1"; then pass "$3"; else fail "$3（文件 $1 中未找到 [$2]）"; fi
}

assert_file_not_contains() {
  if grep -Fq -- "$2" "$1"; then fail "$3（文件 $1 中不应出现 [$2]）"; else pass "$3"; fi
}

assert_file_contains_ci() {
  if grep -Fiq -- "$2" "$1"; then pass "$3"; else fail "$3（文件 $1 中未找到（忽略大小写）[$2]）"; fi
}

assert_text_contains() {
  if [[ "$1" == *"$2"* ]]; then pass "$3"; else fail "$3（文本中缺少 [$2]；实际 [$1]）"; fi
}

csrf_from() {
  { grep -o 'name="_csrf" value="[^"]*"' "$1" || true; } | head -n 1 | sed -E 's/.*value="([^"]*)"/\1/'
}

location_from() {
  { grep -i '^Location:' "$1" || true; } | head -n 1 | sed -E 's/^[^:]+:[[:space:]]*//; s/\r$//'
}

set_cookie_from() {
  { grep -i '^Set-Cookie:' "$1" || true; } | head -n 1 | sed -E 's/^[^:]+:[[:space:]]*//; s/\r$//'
}

extract_edit_id() {
  local file="$1" basepath="$2"
  { grep -o "href=\"${basepath}/[0-9][0-9]*/edit\"" "$file" || true; } | head -n 1 \
    | sed -E 's/.*\/([0-9]+)\/edit.*/\1/'
}

need_id() {
  if [[ -z "$1" ]]; then fail "$2"; else pass "$2（ID=$1）"; fi
}

get() {
  local jar="$1" path="$2" out="$3"
  curl -sS -b "$jar" -c "$jar" -D "${out}.headers" -o "$out" -w '%{http_code}' "$BASE$path"
}

get_query() {
  local jar="$1" path="$2" query="$3" out="$4"
  curl -sS -G -b "$jar" -c "$jar" -D "${out}.headers" -o "$out" -w '%{http_code}' \
    --data-urlencode "q=$query" "$BASE$path"
}

post_form() {
  local jar="$1" path="$2" out="$3"
  shift 3
  curl -sS -b "$jar" -c "$jar" -X POST -D "${out}.headers" -o "$out" -w '%{http_code}' \
    "$BASE$path" "$@"
}

run_login() {
  local base="$1" jar="$2" user="$3" pass="$4" prefix="$5"
  : > "$jar"
  curl -sS -c "$jar" -D "${prefix}_login.headers" -o "${prefix}_login.html" "$base/login"
  local csrf
  csrf="$(csrf_from "${prefix}_login.html")"
  curl -sS -b "$jar" -c "$jar" -X POST -D "${prefix}_post.headers" -o "${prefix}_post.html" \
    -w '%{http_code}' "$base/login" \
    --data-urlencode "_csrf=$csrf" --data-urlencode "username=$user" --data-urlencode "password=$pass"
}

wait_health() {
  local port="$1" pid="$2" log="$3"
  local i
  for i in $(seq 1 120); do
    if curl -fsS "http://127.0.0.1:$port/health" >/dev/null 2>&1; then
      return 0
    fi
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "服务进程已退出，日志：$log" >&2
      cat "$log" >&2 || true
      return 1
    fi
    sleep 0.25
  done
  echo "等待服务启动超时，日志：$log" >&2
  cat "$log" >&2 || true
  return 1
}

stop_server() {
  local pid="$1"
  kill "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
}

run_dbchecks() {
  local log="$1"
  java -cp "$TEST_CLASSES:$CP" clinic.DbChecks "$DB" > "$log"
  cat "$log"
  local n
  n="$(sed -n 's/^DB_CHECKS_OK checks=//p' "$log")"
  if [[ -z "$n" ]]; then fail "DbChecks 未输出成功标记"; fi
  PASS=$((PASS + n))
}

TODAY="$(date +%F)"
LONG_DOC_NAME="$(printf '医%.0s' $(seq 1 31))"
LONG_MED_NAME="$(printf '药%.0s' $(seq 1 81))"
LONG_ADDR="$(printf '址%.0s' $(seq 1 121))"
LONG_DIAG="$(printf '诊%.0s' $(seq 1 501))"

echo "=== [1] 首次启动、表结构、种子与安全响应头 ==="
CLINIC_SESSION_SECONDS=28800 bash "$ROOT/run.sh" --port "$PORT1" --db "$DB" >"$TEST_DIR/server1.log" 2>&1 &
PID1=$!
wait_health "$PORT1" "$PID1" "$TEST_DIR/server1.log"
BASE="http://127.0.0.1:$PORT1"

code="$(curl -sS -o "$TEST_DIR/health.body" -w '%{http_code}' "$BASE/health")"
assert_status 200 "$code" "GET /health 返回 200"
assert_eq "ok" "$(cat "$TEST_DIR/health.body")" "健康检查响应为 ok"

run_dbchecks "$TEST_DIR/dbchecks1.log"

: > "$TEST_DIR/anon.cookies"
code="$(curl -sS -c "$TEST_DIR/anon.cookies" -D "$TEST_DIR/login_get.headers" -o "$TEST_DIR/login_get.html" -w '%{http_code}' "$BASE/login")"
assert_status 200 "$code" "GET /login 可访问"
cookie="$(set_cookie_from "$TEST_DIR/login_get.headers")"
assert_text_contains "$cookie" "HttpOnly" "会话 Cookie 含 HttpOnly"
assert_text_contains "$cookie" "SameSite=Lax" "会话 Cookie 含 SameSite=Lax"
assert_text_contains "$cookie" "Max-Age=28800" "会话 Cookie 含有效期 Max-Age"
assert_file_contains_ci "$TEST_DIR/login_get.headers" "Content-Security-Policy" "响应包含 CSP 安全头"
assert_file_contains "$TEST_DIR/login_get.html" "请输入登录账号" "登录页为中文表单"
assert_file_contains "$TEST_DIR/login_get.html" "_csrf" "登录表单包含 CSRF 隐藏字段"

code="$(curl -sS -o "$TEST_DIR/app.css" -w '%{http_code}' "$BASE/assets/app.css")"
assert_status 200 "$code" "静态样式表可访问"
assert_file_contains "$TEST_DIR/app.css" ".table-wrap" "样式表包含响应式表格样式"
code="$(curl -sS -o "$TEST_DIR/app.js" -w '%{http_code}' "$BASE/assets/app.js")"
assert_status 200 "$code" "原生 JS 可访问"
assert_file_contains "$TEST_DIR/app.js" "window.confirm" "原生 JS 提供敏感操作确认"

printf -v long_query '%4100s' ''
code="$(get_query "$TEST_DIR/anon.cookies" "/login" "${long_query// /x}" "$TEST_DIR/long-query.html")"
assert_status 400 "$code" "超长查询返回 400"
assert_file_contains "$TEST_DIR/long-query.html" "查询参数过长" "超长查询有中文错误提示"

printf -v large_form '%65536s' ''
code="$(post_form "$TEST_DIR/anon.cookies" "/login" "$TEST_DIR/large-form.html" \
  --data-urlencode "username=${large_form// /x}")"
assert_status 413 "$code" "超出大小限制的表单返回 413"
assert_file_contains "$TEST_DIR/large-form.html" "提交内容过大" "过大的表单有中文错误提示"

code="$(curl -sS -D "$TEST_DIR/unauth.headers" -o "$TEST_DIR/unauth.body" -w '%{http_code}' "$BASE/admin/doctors")"
assert_status 303 "$code" "未登录访问管理员路由被重定向"
assert_eq "/login" "$(location_from "$TEST_DIR/unauth.headers")" "未登录重定向到登录页"

code="$(run_login "$BASE" "$TEST_DIR/bad.cookies" admin WrongPass1 "$TEST_DIR/badlogin")"
assert_status 401 "$code" "错误密码登录被拒绝（401）"
assert_file_contains "$TEST_DIR/badlogin_post.html" "账号或密码错误" "登录失败有明确错误提示"

code="$(run_login "$BASE" "$TEST_DIR/sqli.cookies" "admin' OR '1'='1" "x' OR '1'='1" "$TEST_DIR/sqlilogin")"
assert_status 401 "$code" "SQL 注入式登录输入被拒绝"
assert_file_contains "$TEST_DIR/sqlilogin_post.html" "账号或密码错误" "SQL 注入登录提示不泄露信息"

: > "$TEST_DIR/nocsrf.cookies"
curl -sS -c "$TEST_DIR/nocsrf.cookies" -o "$TEST_DIR/nocsrf_login.html" "$BASE/login"
code="$(curl -sS -b "$TEST_DIR/nocsrf.cookies" -X POST -D "$TEST_DIR/nocsrf.headers" -o "$TEST_DIR/nocsrf.body" -w '%{http_code}' "$BASE/login" --data-urlencode "username=admin" --data-urlencode "password=Admin@12345")"
assert_status 403 "$code" "登录 POST 缺失 CSRF 令牌返回 403"
assert_file_contains "$TEST_DIR/nocsrf.body" "安全校验失败" "缺失 CSRF 时有中文提示"

: > "$TEST_DIR/csrfA.cookies"
: > "$TEST_DIR/csrfB.cookies"
curl -sS -c "$TEST_DIR/csrfA.cookies" -o "$TEST_DIR/csrfA.html" "$BASE/login"
curl -sS -c "$TEST_DIR/csrfB.cookies" -o "$TEST_DIR/csrfB.html" "$BASE/login"
CSRF_A="$(csrf_from "$TEST_DIR/csrfA.html")"
code="$(curl -sS -b "$TEST_DIR/csrfA.cookies" -X POST -D "$TEST_DIR/crosscsrf.headers" -o "$TEST_DIR/crosscsrf.body" -w '%{http_code}' "$BASE/login" --data-urlencode "_csrf=$CSRF_A" --data-urlencode "username=admin" --data-urlencode "password=wrongpass" )"
assert_status 401 "$code" "同会话 CSRF 的登录表单通过令牌校验并因密码错误返回 401"
CSRF_B="$(csrf_from "$TEST_DIR/csrfB.html")"
code="$(curl -sS -b "$TEST_DIR/csrfA.cookies" -X POST -D "$TEST_DIR/crosscsrf2.headers" -o "$TEST_DIR/crosscsrf2.body" -w '%{http_code}' "$BASE/login" --data-urlencode "_csrf=$CSRF_B" --data-urlencode "username=admin" --data-urlencode "password=Admin@12345")"
assert_status 403 "$code" "另一会话的 CSRF 令牌不能用于当前会话登录表单"
assert_file_contains "$TEST_DIR/crosscsrf2.body" "安全校验失败" "跨会话 CSRF 被拒绝并提示"

echo "=== [2] 管理员：医生管理 CRUD、检索、校验、停用与会话失效 ==="
ADMIN_JAR="$TEST_DIR/admin.cookies"
code="$(run_login "$BASE" "$ADMIN_JAR" admin Admin@12345 "$TEST_DIR/adminlogin")"
assert_status 303 "$code" "管理员登录成功返回 303"
assert_eq "/admin/doctors" "$(location_from "$TEST_DIR/adminlogin_post.headers")" "管理员登录后跳转医生管理"
cookie="$(set_cookie_from "$TEST_DIR/adminlogin_post.headers")"
assert_text_contains "$cookie" "HttpOnly" "登录后轮换会话 Cookie 仍为 HttpOnly"
assert_text_contains "$cookie" "SameSite=Lax" "登录后轮换会话 Cookie 仍为 SameSite=Lax"

code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/admin_doctors.html")"
assert_status 200 "$code" "管理员医生列表可访问"
assert_file_contains "$TEST_DIR/admin_doctors.html" "登录成功，欢迎 管理员" "登录成功提示可见"
assert_file_contains "$TEST_DIR/admin_doctors.html" "共 10 位医生" "初始医生列表 10 位"
assert_file_contains "$TEST_DIR/admin_doctors.html" "张伟" "列表包含种子医生张伟"
assert_file_contains "$TEST_DIR/admin_doctors.html" "doctor10" "列表包含种子医生 doctor10"
assert_file_contains "$TEST_DIR/admin_doctors.html" "href=\"/admin/medicines\"" "管理员菜单含药品管理"
assert_file_not_contains "$TEST_DIR/admin_doctors.html" "href=\"/doctor/patients\"" "管理员菜单不含医生客户管理"
ADMIN_CSRF="$(csrf_from "$TEST_DIR/admin_doctors.html")"

code="$(get_query "$ADMIN_JAR" "/admin/doctors" "李娜" "$TEST_DIR/admin_doc_search.html")"
assert_status 200 "$code" "医生检索可访问"
assert_file_contains "$TEST_DIR/admin_doc_search.html" "共 1 位医生" "医生按姓名检索命中 1 位"
assert_file_contains "$TEST_DIR/admin_doc_search.html" "李娜" "检索结果包含李娜"
assert_file_not_contains "$TEST_DIR/admin_doc_search.html" "张伟" "医生检索结果不含无关医生"
code="$(get_query "$ADMIN_JAR" "/admin/doctors" "' OR 1=1 --" "$TEST_DIR/admin_doc_sqli.html")"
assert_status 200 "$code" "医生列表 SQL 注入式检索返回 200"
assert_file_contains "$TEST_DIR/admin_doc_sqli.html" "没有找到符合条件的医生" "医生检索参数化 SQL 不返回全部数据"

code="$(get "$ADMIN_JAR" "/admin/doctors/new" "$TEST_DIR/doc_new.html")"
assert_status 200 "$code" "新增医生表单可访问"
assert_file_contains "$TEST_DIR/doc_new.html" "带 <span class=\"req\">*</span> 的为必填项" "表单有中文必填提示"
code="$(post_form "$ADMIN_JAR" "/admin/doctors/new" "$TEST_DIR/doc_create.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "username=testdoc" \
  --data-urlencode "password=Testpass1" --data-urlencode "name=测试医生" \
  --data-urlencode "gender=女" --data-urlencode "title=主治医师" \
  --data-urlencode "phone=13812345678" --data-urlencode "specialty=全科")"
assert_status 303 "$code" "新增医生成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/doc_created.html")"
assert_status 200 "$code" "新增后医生列表可访问"
assert_file_contains "$TEST_DIR/doc_created.html" "已新增医生“测试医生”，登录账号：testdoc" "新增医生成功提示"
assert_file_contains "$TEST_DIR/doc_created.html" "共 11 位医生" "新增后医生数为 11"

code="$(get_query "$ADMIN_JAR" "/admin/doctors" "testdoc" "$TEST_DIR/doc_created_search.html")"
assert_file_contains "$TEST_DIR/doc_created_search.html" "测试医生" "可按账号检索到新增医生"
NEW_DOC_ID="$(extract_edit_id "$TEST_DIR/doc_created_search.html" "/admin/doctors")"
need_id "$NEW_DOC_ID" "解析新增医生 ID"

code="$(get "$ADMIN_JAR" "/admin/doctors/new" "$TEST_DIR/doc_dup_form.html")"
code="$(post_form "$ADMIN_JAR" "/admin/doctors/new" "$TEST_DIR/doc_dup.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "username=DOCTOR1" \
  --data-urlencode "password=Testpass1" --data-urlencode "name=重复账号医生" \
  --data-urlencode "gender=男" --data-urlencode "title=医师" \
  --data-urlencode "phone=13812345670" --data-urlencode "specialty=全科")"
assert_status 422 "$code" "重复账号（大小写不同）新增返回 422"
assert_file_contains "$TEST_DIR/doc_dup.out" "该登录账号已存在，请更换" "重复账号有明确错误提示"
assert_file_contains "$TEST_DIR/doc_dup.out" "value=\"重复账号医生\"" "校验失败保留医生姓名原输入"
assert_file_contains "$TEST_DIR/doc_dup.out" "value=\"DOCTOR1\"" "校验失败保留账号原输入"
assert_file_contains "$TEST_DIR/doc_dup.out" "value=\"13812345670\"" "校验失败保留手机号原输入"
assert_file_not_contains "$TEST_DIR/doc_dup.out" "Testpass1" "校验失败不回显密码"

code="$(post_form "$ADMIN_JAR" "/admin/doctors/new" "$TEST_DIR/doc_invalid.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "username=ab" \
  --data-urlencode "password=short" --data-urlencode "name=$LONG_DOC_NAME" \
  --data-urlencode "gender=未知" --data-urlencode "title=" \
  --data-urlencode "phone=123" --data-urlencode "specialty=")"
assert_status 422 "$code" "医生表单多项无效输入返回 422"
assert_file_contains "$TEST_DIR/doc_invalid.out" "登录账号需为3-30位字母、数字或下划线" "医生账号格式校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "密码长度需为8-64位" "医生密码长度校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "医生姓名不能超过30个字符" "医生姓名长度校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "请选择有效的性别" "医生性别选项校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "请输入职称" "医生职称必填校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "手机号需为11位有效手机号" "医生手机号格式校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "请输入专长/科室" "医生专长必填校验提示"
assert_file_contains "$TEST_DIR/doc_invalid.out" "value=\"ab\"" "医生表单失败保留账号原输入"
assert_file_contains "$TEST_DIR/doc_invalid.out" "value=\"$LONG_DOC_NAME\"" "医生表单失败保留超长姓名原输入"
assert_file_not_contains "$TEST_DIR/doc_invalid.out" "short" "医生表单失败不回显无效密码"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/docs_after_invalid.html")"
assert_file_contains "$TEST_DIR/docs_after_invalid.html" "共 11 位医生" "无效医生输入未写入数据库"

code="$(get "$ADMIN_JAR" "/admin/doctors/$NEW_DOC_ID/edit" "$TEST_DIR/doc_edit.html")"
assert_status 200 "$code" "编辑医生表单可访问"
assert_file_contains "$TEST_DIR/doc_edit.html" "value=\"testdoc\"" "编辑表单回填登录账号"
assert_file_contains "$TEST_DIR/doc_edit.html" "value=\"测试医生\"" "编辑表单回填医生姓名"
assert_file_contains "$TEST_DIR/doc_edit.html" "留空表示不修改密码" "编辑表单提示密码可留空"
code="$(post_form "$ADMIN_JAR" "/admin/doctors/$NEW_DOC_ID/edit" "$TEST_DIR/doc_update.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "username=testdoc2" \
  --data-urlencode "password=" --data-urlencode "name=测试医生二" \
  --data-urlencode "gender=男" --data-urlencode "title=副主任医师" \
  --data-urlencode "phone=13812345679" --data-urlencode "specialty=内科")"
assert_status 303 "$code" "编辑医生成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/doc_updated.html")"
assert_file_contains "$TEST_DIR/doc_updated.html" "医生信息已更新" "编辑医生成功提示"
assert_file_contains "$TEST_DIR/doc_updated.html" "测试医生二" "医生列表显示更新后姓名"
assert_file_contains "$TEST_DIR/doc_updated.html" "testdoc2" "医生列表显示更新后账号"

TESTDOC_JAR="$TEST_DIR/testdoc.cookies"
code="$(run_login "$BASE" "$TESTDOC_JAR" testdoc2 Testpass1 "$TEST_DIR/testdoclogin")"
assert_status 303 "$code" "编辑后医生可用新账号+原密码登录（密码留空未改）"
assert_eq "/doctor/patients" "$(location_from "$TEST_DIR/testdoclogin_post.headers")" "医生登录后跳转客户管理"
code="$(get "$TESTDOC_JAR" "/doctor/patients" "$TEST_DIR/testdoc_patients.html")"
assert_status 200 "$code" "新医生客户列表可访问"
assert_file_contains "$TEST_DIR/testdoc_patients.html" "还没有客户" "新医生列表显示合理空状态"
assert_file_contains "$TEST_DIR/testdoc_patients.html" "欢迎 测试医生二" "医生登录成功提示显示姓名"
assert_file_contains "$TEST_DIR/testdoc_patients.html" "href=\"/doctor/records\"" "医生菜单含病历管理"
assert_file_not_contains "$TEST_DIR/testdoc_patients.html" "href=\"/admin/doctors\"" "医生菜单不含管理员功能"
TESTDOC_CSRF="$(csrf_from "$TEST_DIR/testdoc_patients.html")"

code="$(get "$TESTDOC_JAR" "/admin/doctors" "$TEST_DIR/testdoc_admin.html")"
assert_status 403 "$code" "医生访问管理员路由返回 403"
assert_file_contains "$TEST_DIR/testdoc_admin.html" "无权访问" "医生越权访问有中文拒绝提示"
code="$(post_form "$TESTDOC_JAR" "/admin/doctors/$NEW_DOC_ID/delete" "$TEST_DIR/testdoc_admin_post.out" --data-urlencode "_csrf=$TESTDOC_CSRF")"
assert_status 403 "$code" "医生 POST 管理员删除路由返回 403"
assert_file_contains "$TEST_DIR/testdoc_admin_post.out" "无权访问" "医生越权 POST 被拒绝"

code="$(post_form "$TESTDOC_JAR" "/logout" "$TEST_DIR/testdoc_logout.out" --data-urlencode "_csrf=$TESTDOC_CSRF")"
assert_status 303 "$code" "医生退出登录返回 303"
code="$(get "$TESTDOC_JAR" "/login" "$TEST_DIR/testdoc_logout_login.html")"
assert_status 200 "$code" "退出后回到登录页"
assert_file_contains "$TEST_DIR/testdoc_logout_login.html" "您已安全退出" "退出登录成功提示"
code="$(get "$TESTDOC_JAR" "/doctor/patients" "$TEST_DIR/testdoc_after_logout.html")"
assert_status 303 "$code" "退出后的旧会话 Cookie 不能访问业务页"
assert_eq "/login" "$(location_from "$TEST_DIR/testdoc_after_logout.html.headers")" "退出后重定向登录页"

code="$(post_form "$ADMIN_JAR" "/admin/doctors/$NEW_DOC_ID/edit" "$TEST_DIR/doc_pwreset.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "username=testdoc2" \
  --data-urlencode "password=Newpass123" --data-urlencode "name=测试医生二" \
  --data-urlencode "gender=男" --data-urlencode "title=副主任医师" \
  --data-urlencode "phone=13812345679" --data-urlencode "specialty=内科")"
assert_status 303 "$code" "管理员重置医生密码成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/doc_pwreset_done.html")"
assert_file_contains "$TEST_DIR/doc_pwreset_done.html" "医生信息已更新" "重置医生密码后更新提示"
code="$(run_login "$BASE" "$TEST_DIR/testdoc_oldpw.cookies" testdoc2 Testpass1 "$TEST_DIR/testdoc_oldpw_login")"
assert_status 401 "$code" "重置密码后旧密码不能登录"
code="$(run_login "$BASE" "$TEST_DIR/testdoc_newpw.cookies" testdoc2 Newpass123 "$TEST_DIR/testdoc_newpw_login")"
assert_status 303 "$code" "重置密码后新密码可登录"
code="$(get "$TEST_DIR/testdoc_newpw.cookies" "/doctor/patients" "$TEST_DIR/testdoc_newpw_patients.html")"
assert_status 200 "$code" "重置密码后新会话可访问客户列表"
assert_file_contains "$TEST_DIR/testdoc_newpw_patients.html" "欢迎 测试医生二" "重置密码后登录身份正确"
TESTDOC_NEW_CSRF="$(csrf_from "$TEST_DIR/testdoc_newpw_patients.html")"
code="$(post_form "$TEST_DIR/testdoc_newpw.cookies" "/logout" "$TEST_DIR/testdoc_newpw_logout.out" --data-urlencode "_csrf=$TESTDOC_NEW_CSRF")"
assert_status 303 "$code" "重置密码后测试医生退出登录"

code="$(post_form "$ADMIN_JAR" "/admin/doctors/$NEW_DOC_ID/delete" "$TEST_DIR/doc_delete.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 303 "$code" "管理员删除无客户医生成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/doc_deleted.html")"
assert_file_contains "$TEST_DIR/doc_deleted.html" "已删除医生“测试医生二”" "删除医生成功提示"
assert_file_contains "$TEST_DIR/doc_deleted.html" "共 10 位医生" "删除后医生数恢复为 10"
code="$(get_query "$ADMIN_JAR" "/admin/doctors" "testdoc2" "$TEST_DIR/doc_deleted_search.html")"
assert_file_contains "$TEST_DIR/doc_deleted_search.html" "没有找到符合条件的医生" "删除后检索不到该医生"
code="$(run_login "$BASE" "$TEST_DIR/testdoc_deleted.cookies" testdoc2 Testpass1 "$TEST_DIR/testdoc_deleted_login")"
assert_status 401 "$code" "已删除医生无法登录"
assert_file_contains "$TEST_DIR/testdoc_deleted_login_post.html" "账号或密码错误" "已删除医生登录提示账号或密码错误"

D2_JAR="$TEST_DIR/d2.cookies"
code="$(run_login "$BASE" "$D2_JAR" doctor2 Doctor@12345 "$TEST_DIR/d2login")"
assert_status 303 "$code" "种子医生 doctor2 登录成功"
code="$(get "$D2_JAR" "/doctor/patients" "$TEST_DIR/d2_patients.html")"
assert_status 200 "$code" "doctor2 客户列表可访问"
assert_file_contains "$TEST_DIR/d2_patients.html" "赵敏" "doctor2 可见归属客户赵敏"
assert_file_contains "$TEST_DIR/d2_patients.html" "孙浩" "doctor2 可见归属客户孙浩"
code="$(get "$D2_JAR" "/doctor/records" "$TEST_DIR/d2_records.html")"
assert_file_contains "$TEST_DIR/d2_records.html" "慢性胃炎" "doctor2 可见自己的病历"
assert_file_contains "$TEST_DIR/d2_records.html" "原发性高血压（1级）" "doctor2 可见第二份病历"
D2_CSRF="$(csrf_from "$TEST_DIR/d2_patients.html")"

code="$(post_form "$ADMIN_JAR" "/admin/doctors/2/toggle-active" "$TEST_DIR/d2_disable.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 303 "$code" "管理员停用 doctor2 返回 303"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/d2_disabled.html")"
assert_file_contains "$TEST_DIR/d2_disabled.html" "已停用医生“李娜”" "停用医生成功提示"
assert_file_contains "$TEST_DIR/d2_disabled.html" "badge-off" "医生列表显示停用状态"
code="$(get "$D2_JAR" "/doctor/patients" "$TEST_DIR/d2_old_session.html")"
assert_status 303 "$code" "被停用医生的既有会话立即失效"
assert_eq "/login" "$(location_from "$TEST_DIR/d2_old_session.html.headers")" "既有会话失效后重定向登录页"
code="$(run_login "$BASE" "$TEST_DIR/d2_disabled.cookies" doctor2 Doctor@12345 "$TEST_DIR/d2_disabled_login")"
assert_status 401 "$code" "被停用医生不能重新登录"
assert_file_contains "$TEST_DIR/d2_disabled_login_post.html" "账号已停用，请联系管理员" "停用账号登录有明确提示"
code="$(get_query "$ADMIN_JAR" "/admin/doctors" "李娜" "$TEST_DIR/d2_disabled_search.html")"
assert_file_contains "$TEST_DIR/d2_disabled_search.html" "停用" "停用后医生列表状态正确"
assert_file_contains "$TEST_DIR/d2_disabled_search.html" ">2</td>" "停用后医生客户数及业务记录仍保留"
code="$(post_form "$ADMIN_JAR" "/admin/doctors/2/toggle-active" "$TEST_DIR/d2_enable.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 303 "$code" "管理员重新启用 doctor2 返回 303"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/d2_enabled.html")"
assert_file_contains "$TEST_DIR/d2_enabled.html" "已启用医生“李娜”" "启用医生成功提示"

D2B_JAR="$TEST_DIR/d2b.cookies"
code="$(run_login "$BASE" "$D2B_JAR" doctor2 Doctor@12345 "$TEST_DIR/d2blogin")"
assert_status 303 "$code" "启用后 doctor2 可重新登录"
code="$(get "$D2B_JAR" "/doctor/patients" "$TEST_DIR/d2b_patients.html")"
assert_file_contains "$TEST_DIR/d2b_patients.html" "赵敏" "重新启用后客户记录保留"
assert_file_contains "$TEST_DIR/d2b_patients.html" "孙浩" "重新启用后第二位客户保留"
code="$(get "$D2B_JAR" "/doctor/records" "$TEST_DIR/d2b_records.html")"
assert_file_contains "$TEST_DIR/d2b_records.html" "慢性胃炎" "重新启用后病历记录保留"
assert_file_contains "$TEST_DIR/d2b_records.html" "原发性高血压（1级）" "重新启用后第二份病历保留"
D2B_CSRF="$(csrf_from "$TEST_DIR/d2b_patients.html")"

code="$(post_form "$ADMIN_JAR" "/admin/doctors/2/delete" "$TEST_DIR/doc_delete_blocked.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 303 "$code" "删除名下仍有客户的医生被业务规则拒绝并重定向"
code="$(get "$ADMIN_JAR" "/admin/doctors" "$TEST_DIR/doc_delete_blocked.html")"
assert_file_contains "$TEST_DIR/doc_delete_blocked.html" "该医生名下仍有2位客户，不能删除；可改为停用，停用后业务记录会保留" "删除有客户医生提示改为停用"
code="$(get_query "$ADMIN_JAR" "/admin/doctors" "李娜" "$TEST_DIR/doc_delete_blocked_search.html")"
assert_file_contains "$TEST_DIR/doc_delete_blocked_search.html" "李娜" "被拒绝删除的医生仍然存在"

echo "=== [3] 管理员：药品管理 CRUD、校验、转义与越权/CSRF ==="
code="$(get "$ADMIN_JAR" "/admin/medicines" "$TEST_DIR/admin_meds.html")"
assert_status 200 "$code" "管理员药品列表可访问"
assert_file_contains "$TEST_DIR/admin_meds.html" "共 12 种药品" "初始药品 12 种"
assert_file_contains "$TEST_DIR/admin_meds.html" "阿莫西林胶囊" "列表包含种子药品"
assert_file_contains "$TEST_DIR/admin_meds.html" "医用退热贴" "列表包含第二类种子药品"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "消化系统" "$TEST_DIR/admin_med_search.html")"
assert_file_contains "$TEST_DIR/admin_med_search.html" "蒙脱石散" "药品按类别检索命中蒙脱石散"
assert_file_contains "$TEST_DIR/admin_med_search.html" "奥美拉唑肠溶胶囊" "药品按类别检索命中奥美拉唑"
assert_file_not_contains "$TEST_DIR/admin_med_search.html" "阿莫西林胶囊" "药品检索不含无关药品"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "' OR 1=1 --" "$TEST_DIR/admin_med_sqli.html")"
assert_file_contains "$TEST_DIR/admin_med_sqli.html" "没有找到符合条件的药品" "药品检索参数化 SQL 不返回全部数据"

code="$(get "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/med_new.html")"
assert_status 200 "$code" "新增药品表单可访问"
code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/med_create.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=测试药品" \
  --data-urlencode "category=测试类别" --data-urlencode "specification=10mg*10片" \
  --data-urlencode "unit=盒" --data-urlencode "stock=25" \
  --data-urlencode "price=12.50" --data-urlencode "manufacturer=测试药厂")"
assert_status 303 "$code" "新增药品成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/medicines" "$TEST_DIR/med_created.html")"
assert_file_contains "$TEST_DIR/med_created.html" "已新增药品“测试药品（10mg*10片）”" "新增药品成功提示"
assert_file_contains "$TEST_DIR/med_created.html" "共 13 种药品" "新增后药品数为 13"
assert_file_contains "$TEST_DIR/med_created.html" "12.50" "列表显示格式化价格"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "测试药品" "$TEST_DIR/med_created_search.html")"
NEW_MED_ID="$(extract_edit_id "$TEST_DIR/med_created_search.html" "/admin/medicines")"
need_id "$NEW_MED_ID" "解析新增药品 ID"

code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/med_long.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=$LONG_MED_NAME" \
  --data-urlencode "category=测试类别" --data-urlencode "specification=测试规格" \
  --data-urlencode "unit=盒" --data-urlencode "stock=1" \
  --data-urlencode "price=1.00" --data-urlencode "manufacturer=")"
assert_status 422 "$code" "药品名称超长返回 422"
assert_file_contains "$TEST_DIR/med_long.out" "药品名称不能超过80个字符" "药品名称长度校验提示"
assert_file_contains "$TEST_DIR/med_long.out" "value=\"$LONG_MED_NAME\"" "药品名称超长校验保留原输入"

code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/med_invalid.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=" \
  --data-urlencode "category=保留类别" --data-urlencode "specification=测试规格" \
  --data-urlencode "unit=盒" --data-urlencode "stock=-5" \
  --data-urlencode "price=12.345" --data-urlencode "manufacturer=保留厂家")"
assert_status 422 "$code" "药品无效输入返回 422"
assert_file_contains "$TEST_DIR/med_invalid.out" "请输入药品名称" "药品必填校验提示"
assert_file_contains "$TEST_DIR/med_invalid.out" "库存数量需为0-999999之间的整数" "药品库存范围校验提示"
assert_file_contains "$TEST_DIR/med_invalid.out" "价格需为0-99999.99之间、最多两位小数的金额" "药品价格格式校验提示"
assert_file_contains "$TEST_DIR/med_invalid.out" "value=\"保留类别\"" "药品校验失败保留类别输入"
assert_file_contains "$TEST_DIR/med_invalid.out" "value=\"-5\"" "药品校验失败保留库存输入"
assert_file_contains "$TEST_DIR/med_invalid.out" "value=\"12.345\"" "药品校验失败保留价格输入"
assert_file_contains "$TEST_DIR/med_invalid.out" "value=\"保留厂家\"" "药品校验失败保留厂家输入"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "保留类别" "$TEST_DIR/med_invalid_search.html")"
assert_file_contains "$TEST_DIR/med_invalid_search.html" "没有找到符合条件的药品" "校验失败未写入药品数据"

code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/med_dup.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=阿莫西林胶囊" \
  --data-urlencode "category=抗生素" --data-urlencode "specification=0.25g*24粒" \
  --data-urlencode "unit=盒" --data-urlencode "stock=1" --data-urlencode "price=1.00")"
assert_status 422 "$code" "同名同规格药品重复新增返回 422"
assert_file_contains "$TEST_DIR/med_dup.out" "已存在同名同规格的药品" "重复药品有明确提示"
assert_file_contains "$TEST_DIR/med_dup.out" "value=\"阿莫西林胶囊\"" "重复药品校验保留名称输入"

code="$(get "$ADMIN_JAR" "/admin/medicines/$NEW_MED_ID/edit" "$TEST_DIR/med_edit.html")"
assert_status 200 "$code" "编辑药品表单可访问"
assert_file_contains "$TEST_DIR/med_edit.html" "value=\"测试药品\"" "编辑药品回填名称"
assert_file_contains "$TEST_DIR/med_edit.html" "value=\"12.50\"" "编辑药品回填价格"
code="$(post_form "$ADMIN_JAR" "/admin/medicines/$NEW_MED_ID/edit" "$TEST_DIR/med_update.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=测试药品" \
  --data-urlencode "category=更新类别" --data-urlencode "specification=10mg*10片" \
  --data-urlencode "unit=瓶" --data-urlencode "stock=30" \
  --data-urlencode "price=9.90" --data-urlencode "manufacturer=更新药厂")"
assert_status 303 "$code" "编辑药品成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/medicines" "$TEST_DIR/med_updated.html")"
assert_file_contains "$TEST_DIR/med_updated.html" "药品信息已更新" "编辑药品成功提示"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "测试药品" "$TEST_DIR/med_updated_search.html")"
assert_file_contains "$TEST_DIR/med_updated_search.html" "更新类别" "编辑后的药品类别已保存"
assert_file_contains "$TEST_DIR/med_updated_search.html" "¥9.90" "编辑后的价格显示正确"
assert_file_contains "$TEST_DIR/med_updated_search.html" "更新药厂" "编辑后的厂家已保存"

code="$(post_form "$ADMIN_JAR" "/admin/medicines/$NEW_MED_ID/edit" "$TEST_DIR/med_xss_update.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=<script>alert(1)</script>" \
  --data-urlencode "category=更新类别" --data-urlencode "specification=10mg*10片" \
  --data-urlencode "unit=瓶" --data-urlencode "stock=30" \
  --data-urlencode "price=9.90" --data-urlencode "manufacturer=更新药厂")"
assert_status 303 "$code" "含 HTML 字符的药品名称可保存（输出时转义）"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "alert" "$TEST_DIR/med_xss.html")"
assert_status 200 "$code" "检索含 HTML 字符药品返回 200"
assert_file_contains "$TEST_DIR/med_xss.html" "&lt;script&gt;alert(1)&lt;/script&gt;" "药品名称输出经过 HTML 转义"
assert_file_not_contains "$TEST_DIR/med_xss.html" "<script>alert(1)</script>" "页面不输出未转义脚本标签"

code="$(post_form "$ADMIN_JAR" "/admin/medicines/$NEW_MED_ID/delete" "$TEST_DIR/med_delete.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 303 "$code" "删除药品成功返回 303"
code="$(get "$ADMIN_JAR" "/admin/medicines" "$TEST_DIR/med_deleted.html")"
assert_file_contains "$TEST_DIR/med_deleted.html" "药品已删除" "删除药品成功提示"
assert_file_contains "$TEST_DIR/med_deleted.html" "共 12 种药品" "删除后药品数恢复为 12"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "alert" "$TEST_DIR/med_deleted_search.html")"
assert_file_contains "$TEST_DIR/med_deleted_search.html" "没有找到符合条件的药品" "删除后检索不到该药品"

code="$(get "$ADMIN_JAR" "/doctor/patients" "$TEST_DIR/admin_doctor_route.html")"
assert_status 403 "$code" "管理员访问医生客户路由返回 403"
assert_file_contains "$TEST_DIR/admin_doctor_route.html" "无权访问" "管理员越权访问有中文拒绝提示"
code="$(post_form "$ADMIN_JAR" "/doctor/records/1/delete" "$TEST_DIR/admin_doctor_post.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 403 "$code" "管理员 POST 医生病历删除路由返回 403"

code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/med_nocsrf.out" \
  --data-urlencode "name=无令牌药品" --data-urlencode "category=测试" \
  --data-urlencode "specification=1片" --data-urlencode "unit=盒" \
  --data-urlencode "stock=1" --data-urlencode "price=1.00")"
assert_status 403 "$code" "管理员 POST 缺失 CSRF 返回 403"
assert_file_contains "$TEST_DIR/med_nocsrf.out" "安全校验失败" "管理员 POST 缺失 CSRF 有中文提示"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "无令牌药品" "$TEST_DIR/med_nocsrf_search.html")"
assert_file_contains "$TEST_DIR/med_nocsrf_search.html" "没有找到符合条件的药品" "缺失 CSRF 的请求未写入数据"

echo "=== [4] 医生：客户与病历 CRUD、跨医生隔离、有效状态与输入校验 ==="
D1_JAR="$TEST_DIR/d1.cookies"
code="$(run_login "$BASE" "$D1_JAR" doctor1 Doctor@12345 "$TEST_DIR/d1login")"
assert_status 303 "$code" "种子医生 doctor1 登录成功"
assert_eq "/doctor/patients" "$(location_from "$TEST_DIR/d1login_post.headers")" "doctor1 登录后跳转客户管理"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/d1_patients.html")"
assert_status 200 "$code" "doctor1 客户列表可访问"
assert_file_contains "$TEST_DIR/d1_patients.html" "欢迎 张伟" "doctor1 登录提示显示姓名"
assert_file_contains "$TEST_DIR/d1_patients.html" "王芳" "doctor1 可见客户王芳"
assert_file_contains "$TEST_DIR/d1_patients.html" "李小明" "doctor1 可见客户李小明"
assert_file_not_contains "$TEST_DIR/d1_patients.html" "赵敏" "doctor1 客户列表不含 doctor2 的客户"
assert_file_not_contains "$TEST_DIR/d1_patients.html" "周欣" "doctor1 客户列表不含 doctor3 的客户"
assert_file_contains "$TEST_DIR/d1_patients.html" "共 2 位客户" "doctor1 初始客户数为 2"
D1_CSRF="$(csrf_from "$TEST_DIR/d1_patients.html")"

code="$(get_query "$D1_JAR" "/doctor/patients" "王芳" "$TEST_DIR/d1_patient_search.html")"
assert_file_contains "$TEST_DIR/d1_patient_search.html" "共 1 位客户" "doctor1 客户按姓名检索命中 1 位"
assert_file_not_contains "$TEST_DIR/d1_patient_search.html" "李小明" "客户检索结果不含无关客户"
code="$(get_query "$D1_JAR" "/doctor/patients" "' OR 1=1 --" "$TEST_DIR/d1_patient_sqli.html")"
assert_file_contains "$TEST_DIR/d1_patient_sqli.html" "没有找到符合条件的客户" "客户检索参数化 SQL 不返回全部数据"
code="$(get_query "$D1_JAR" "/doctor/patients" "%" "$TEST_DIR/d1_patient_like.html")"
assert_file_contains "$TEST_DIR/d1_patient_like.html" "没有找到符合条件的客户" "客户检索转义 LIKE 通配符 %"

code="$(get "$D1_JAR" "/doctor/records" "$TEST_DIR/d1_records.html")"
assert_status 200 "$code" "doctor1 病历列表可访问"
assert_file_contains "$TEST_DIR/d1_records.html" "急性上呼吸道感染" "doctor1 可见自己的病历"
assert_file_contains "$TEST_DIR/d1_records.html" "普通感冒" "doctor1 可见第二份病历"
assert_file_not_contains "$TEST_DIR/d1_records.html" "慢性胃炎" "doctor1 病历列表不含 doctor2 病历"
assert_file_not_contains "$TEST_DIR/d1_records.html" "急性支气管炎" "doctor1 病历列表不含 doctor3 病历"
assert_file_contains "$TEST_DIR/d1_records.html" "共 2 份病历" "doctor1 初始病历数为 2"
code="$(get_query "$D1_JAR" "/doctor/records" "王芳" "$TEST_DIR/d1_record_search.html")"
assert_file_contains "$TEST_DIR/d1_record_search.html" "急性上呼吸道感染" "doctor1 病历按客户姓名检索命中"
assert_file_not_contains "$TEST_DIR/d1_record_search.html" "普通感冒" "病历检索结果不含无关病历"
code="$(get_query "$D1_JAR" "/doctor/records" "' OR 1=1 --" "$TEST_DIR/d1_record_sqli.html")"
assert_file_contains "$TEST_DIR/d1_record_sqli.html" "没有找到符合条件的病历" "病历检索参数化 SQL 不返回全部数据"

# 跨会话 CSRF：用 doctor1 会话的令牌提交管理员表单
code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/cross_session_csrf.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "name=跨会话令牌药品" \
  --data-urlencode "category=测试" --data-urlencode "specification=1片" \
  --data-urlencode "unit=盒" --data-urlencode "stock=1" --data-urlencode "price=1.00")"
assert_status 403 "$code" "医生会话的 CSRF 令牌不能提交管理员表单"
assert_file_contains "$TEST_DIR/cross_session_csrf.out" "安全校验失败" "跨会话 CSRF 提交被拒绝并提示"

code="$(get "$D1_JAR" "/doctor/patients/new" "$TEST_DIR/patient_new.html")"
assert_status 200 "$code" "新增客户表单可访问"
code="$(post_form "$D1_JAR" "/doctor/patients/new" "$TEST_DIR/patient_create.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "name=测试客户" \
  --data-urlencode "gender=女" --data-urlencode "birthDate=1990-01-01" \
  --data-urlencode "phone=13912345678" --data-urlencode "address=测试地址" \
  --data-urlencode "active=1")"
assert_status 303 "$code" "新增客户成功返回 303"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/patient_created.html")"
assert_file_contains "$TEST_DIR/patient_created.html" "已新增客户“测试客户”" "新增客户成功提示"
assert_file_contains "$TEST_DIR/patient_created.html" "共 3 位客户" "新增后客户数为 3"
code="$(get_query "$D1_JAR" "/doctor/patients" "测试客户" "$TEST_DIR/patient_created_search.html")"
NEW_PATIENT_ID="$(extract_edit_id "$TEST_DIR/patient_created_search.html" "/doctor/patients")"
need_id "$NEW_PATIENT_ID" "解析新增客户 ID"

code="$(post_form "$D1_JAR" "/doctor/patients/new" "$TEST_DIR/patient_invalid.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "name=" \
  --data-urlencode "gender=女" --data-urlencode "birthDate=2025-02-30" \
  --data-urlencode "phone=123" --data-urlencode "address=保留地址输入值" \
  --data-urlencode "active=1")"
assert_status 422 "$code" "客户无效输入返回 422"
assert_file_contains "$TEST_DIR/patient_invalid.out" "请输入客户姓名" "客户姓名必填校验提示"
assert_file_contains "$TEST_DIR/patient_invalid.out" "请输入有效的出生日期" "客户出生日期非法日历校验提示"
assert_file_contains "$TEST_DIR/patient_invalid.out" "手机号需为11位有效手机号" "客户手机号格式校验提示"
assert_file_contains "$TEST_DIR/patient_invalid.out" "value=\"2025-02-30\"" "客户校验失败保留出生日期输入"
assert_file_contains "$TEST_DIR/patient_invalid.out" "value=\"123\"" "客户校验失败保留手机号输入"
assert_file_contains "$TEST_DIR/patient_invalid.out" "value=\"保留地址输入值\"" "客户校验失败保留地址输入"
code="$(post_form "$D1_JAR" "/doctor/patients/new" "$TEST_DIR/patient_future.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "name=未来出生" \
  --data-urlencode "gender=女" --data-urlencode "birthDate=2099-01-01" \
  --data-urlencode "phone=13912345677" --data-urlencode "address=" \
  --data-urlencode "active=1")"
assert_status 422 "$code" "未来出生日期返回 422"
assert_file_contains "$TEST_DIR/patient_future.out" "出生日期需在1900-01-01至今天之间" "未来出生日期有范围提示"
assert_file_contains "$TEST_DIR/patient_future.out" "value=\"2099-01-01\"" "未来出生日期校验保留原输入"
code="$(post_form "$D1_JAR" "/doctor/patients/new" "$TEST_DIR/patient_long_address.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "name=地址超长" \
  --data-urlencode "gender=女" --data-urlencode "birthDate=1990-01-01" \
  --data-urlencode "phone=13912345677" --data-urlencode "address=$LONG_ADDR" \
  --data-urlencode "active=1")"
assert_status 422 "$code" "客户地址超长返回 422"
assert_file_contains "$TEST_DIR/patient_long_address.out" "联系地址不能超过120个字符" "客户地址长度校验提示"
assert_file_contains "$TEST_DIR/patient_long_address.out" "value=\"$LONG_ADDR\"" "客户地址超长校验保留原输入"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/patients_after_invalid.html")"
assert_file_contains "$TEST_DIR/patients_after_invalid.html" "共 3 位客户" "无效客户输入未写入数据库"

code="$(get "$D1_JAR" "/doctor/patients/$NEW_PATIENT_ID/edit" "$TEST_DIR/patient_edit.html")"
assert_status 200 "$code" "编辑客户表单可访问"
assert_file_contains "$TEST_DIR/patient_edit.html" "value=\"测试客户\"" "编辑客户回填姓名"
code="$(post_form "$D1_JAR" "/doctor/patients/$NEW_PATIENT_ID/edit" "$TEST_DIR/patient_update.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "name=测试客户改" \
  --data-urlencode "gender=女" --data-urlencode "birthDate=1990-01-01" \
  --data-urlencode "phone=13987654321" --data-urlencode "address=更新地址" \
  --data-urlencode "active=1")"
assert_status 303 "$code" "编辑客户成功返回 303"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/patient_updated.html")"
assert_file_contains "$TEST_DIR/patient_updated.html" "客户信息已更新" "编辑客户成功提示"
assert_file_contains "$TEST_DIR/patient_updated.html" "测试客户改" "客户列表显示更新后姓名"
assert_file_contains "$TEST_DIR/patient_updated.html" "13987654321" "客户列表显示更新后手机号"
assert_file_contains "$TEST_DIR/patient_updated.html" "更新地址" "客户列表显示更新后地址"

# doctor2 跨医生读写尝试
code="$(get "$D2B_JAR" "/doctor/patients" "$TEST_DIR/d2b_patients_after.html")"
assert_file_not_contains "$TEST_DIR/d2b_patients_after.html" "测试客户改" "doctor2 列表看不到 doctor1 新建客户"
assert_file_contains "$TEST_DIR/d2b_patients_after.html" "共 2 位客户" "doctor2 客户数仍为 2"
code="$(get "$D2B_JAR" "/doctor/patients/$NEW_PATIENT_ID/edit" "$TEST_DIR/d2b_cross_patient_get.html")"
assert_status 404 "$code" "doctor2 查看 doctor1 客户编辑页返回 404"
assert_file_contains "$TEST_DIR/d2b_cross_patient_get.html" "记录不存在" "跨医生访问返回不存在提示"
code="$(post_form "$D2B_JAR" "/doctor/patients/$NEW_PATIENT_ID/edit" "$TEST_DIR/d2b_cross_patient_post.out" \
  --data-urlencode "_csrf=$D2B_CSRF" --data-urlencode "name=越权篡改" \
  --data-urlencode "gender=女" --data-urlencode "birthDate=1990-01-01" \
  --data-urlencode "phone=13987654321" --data-urlencode "address=x" --data-urlencode "active=1")"
assert_status 404 "$code" "doctor2 编辑 doctor1 客户返回 404"
code="$(post_form "$D2B_JAR" "/doctor/patients/$NEW_PATIENT_ID/delete" "$TEST_DIR/d2b_cross_patient_delete.out" --data-urlencode "_csrf=$D2B_CSRF")"
assert_status 404 "$code" "doctor2 删除 doctor1 客户返回 404"
code="$(get "$D2B_JAR" "/doctor/records/1/edit" "$TEST_DIR/d2b_cross_record_get.html")"
assert_status 404 "$code" "doctor2 查看 doctor1 病历编辑页返回 404"
code="$(post_form "$D2B_JAR" "/doctor/records/1/edit" "$TEST_DIR/d2b_cross_record_post.out" \
  --data-urlencode "_csrf=$D2B_CSRF" --data-urlencode "patientId=3" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=越权" \
  --data-urlencode "diagnosis=越权" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 404 "$code" "doctor2 编辑 doctor1 病历返回 404"
code="$(post_form "$D2B_JAR" "/doctor/records/1/delete" "$TEST_DIR/d2b_cross_record_delete.out" --data-urlencode "_csrf=$D2B_CSRF")"
assert_status 404 "$code" "doctor2 删除 doctor1 病历返回 404"
code="$(post_form "$D2B_JAR" "/doctor/records/new" "$TEST_DIR/d2b_cross_record_new.out" \
  --data-urlencode "_csrf=$D2B_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=跨医生新建" \
  --data-urlencode "diagnosis=应被拒绝" --data-urlencode "prescription=" --data-urlencode "notes=保留备注")"
assert_status 422 "$code" "doctor2 用 doctor1 客户新建病历返回 422"
assert_file_contains "$TEST_DIR/d2b_cross_record_new.out" "所选客户不存在、不属于当前医生或已停用" "跨医生新建病历被明确拒绝"
assert_file_contains "$TEST_DIR/d2b_cross_record_new.out" "保留备注" "跨医生新建病历校验保留原输入"
code="$(get "$D2B_JAR" "/doctor/records" "$TEST_DIR/d2b_records_after_cross.html")"
assert_file_contains "$TEST_DIR/d2b_records_after_cross.html" "共 2 份病历" "跨医生尝试未增加 doctor2 病历"
code="$(get "$D1_JAR" "/doctor/records/1/edit" "$TEST_DIR/d1_record1_after_cross.html")"
assert_status 200 "$code" "doctor1 病历 1 编辑页仍可访问"
assert_file_contains "$TEST_DIR/d1_record1_after_cross.html" "value=\"1\" selected>王芳" "doctor1 病历 1 未被越权修改"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/d1_patients_after_cross.html")"
assert_file_contains "$TEST_DIR/d1_patients_after_cross.html" "测试客户改" "doctor1 新建客户未被越权修改或删除"

code="$(get "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_new.html")"
assert_status 200 "$code" "新增病历表单可访问"
assert_file_contains "$TEST_DIR/record_new.html" "测试客户改" "病历客户下拉包含归属有效客户"
assert_file_not_contains "$TEST_DIR/record_new.html" "赵敏" "病历客户下拉不含其他医生客户"
code="$(post_form "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_invalid1.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=2099-01-01" --data-urlencode "chiefComplaint=" \
  --data-urlencode "diagnosis=" --data-urlencode "prescription=保留处方内容" \
  --data-urlencode "notes=保留医嘱内容")"
assert_status 422 "$code" "病历无效输入（必填/未来日期）返回 422"
assert_file_contains "$TEST_DIR/record_invalid1.out" "请输入主诉" "病历主诉必填校验提示"
assert_file_contains "$TEST_DIR/record_invalid1.out" "请输入诊断" "病历诊断必填校验提示"
assert_file_contains "$TEST_DIR/record_invalid1.out" "就诊日期不能晚于今天" "病历未来日期校验提示"
assert_file_contains "$TEST_DIR/record_invalid1.out" "保留处方内容" "病历校验失败保留处方输入"
assert_file_contains "$TEST_DIR/record_invalid1.out" "保留医嘱内容" "病历校验失败保留医嘱输入"
assert_file_contains "$TEST_DIR/record_invalid1.out" "value=\"$NEW_PATIENT_ID\" selected" "病历校验失败保留所选客户"
code="$(post_form "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_invalid2.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=2025-02-30" --data-urlencode "chiefComplaint=测试主诉" \
  --data-urlencode "diagnosis=测试诊断" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 422 "$code" "病历非法日历日期返回 422"
assert_file_contains "$TEST_DIR/record_invalid2.out" "请输入有效的就诊日期" "病历非法日期有提示"
assert_file_contains "$TEST_DIR/record_invalid2.out" "value=\"2025-02-30\"" "病历非法日期校验保留原输入"
code="$(post_form "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_invalid3.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=1989-12-31" --data-urlencode "chiefComplaint=测试主诉" \
  --data-urlencode "diagnosis=测试诊断" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 422 "$code" "就诊日期早于客户出生日期返回 422"
assert_file_contains "$TEST_DIR/record_invalid3.out" "就诊日期不能早于客户出生日期" "就诊日期早于出生日期有提示"
code="$(post_form "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_invalid4.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=3" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=测试主诉" \
  --data-urlencode "diagnosis=测试诊断" --data-urlencode "prescription=保留处方" --data-urlencode "notes=")"
assert_status 422 "$code" "使用其他医生客户新建病历返回 422"
assert_file_contains "$TEST_DIR/record_invalid4.out" "所选客户不存在、不属于当前医生或已停用" "跨医生客户新建病历被拒绝"
assert_file_contains "$TEST_DIR/record_invalid4.out" "保留处方" "无效病历提交保留处方原输入"

code="$(post_form "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_long_diag.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=测试主诉" \
  --data-urlencode "diagnosis=$LONG_DIAG" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 422 "$code" "病历诊断超长返回 422"
assert_file_contains "$TEST_DIR/record_long_diag.out" "诊断不能超过500个字符" "病历诊断长度校验提示"
assert_file_contains "$TEST_DIR/record_long_diag.out" "$LONG_DIAG" "病历诊断超长校验保留原输入"

code="$(post_form "$D1_JAR" "/doctor/records/new" "$TEST_DIR/record_create.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=测试主诉" \
  --data-urlencode "diagnosis=测试诊断" --data-urlencode "prescription=测试处方" \
  --data-urlencode "notes=测试医嘱")"
assert_status 303 "$code" "新增病历成功返回 303"
code="$(get "$D1_JAR" "/doctor/records" "$TEST_DIR/record_created.html")"
assert_file_contains "$TEST_DIR/record_created.html" "病历已新增" "新增病历成功提示"
assert_file_contains "$TEST_DIR/record_created.html" "测试客户改" "病历列表显示归属客户"
assert_file_contains "$TEST_DIR/record_created.html" "测试诊断" "病历列表显示诊断"
code="$(get_query "$D1_JAR" "/doctor/records" "测试诊断" "$TEST_DIR/record_created_search.html")"
NEW_RECORD_ID="$(extract_edit_id "$TEST_DIR/record_created_search.html" "/doctor/records")"
need_id "$NEW_RECORD_ID" "解析新增病历 ID"
assert_file_contains "$TEST_DIR/record_created_search.html" "测试主诉" "病历检索结果包含主诉"
assert_file_contains "$TEST_DIR/record_created_search.html" "测试处方" "病历检索结果包含处方"
assert_file_contains "$TEST_DIR/record_created_search.html" "测试医嘱" "病历检索结果包含医嘱"

code="$(post_form "$D1_JAR" "/doctor/patients/$NEW_PATIENT_ID/delete" "$TEST_DIR/patient_delete_blocked.out" --data-urlencode "_csrf=$D1_CSRF")"
assert_status 303 "$code" "删除有病历客户被业务规则拒绝并重定向"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/patient_delete_blocked.html")"
assert_file_contains "$TEST_DIR/patient_delete_blocked.html" "该客户存在1份病历，请先删除相关病历后再删除客户" "删除有病历客户提示先删除病历"
assert_file_contains "$TEST_DIR/patient_delete_blocked.html" "测试客户改" "被拒绝删除的客户仍然存在"

code="$(post_form "$D1_JAR" "/doctor/records/1/edit" "$TEST_DIR/record_cross_patient_edit.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=3" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=测试主诉" \
  --data-urlencode "diagnosis=测试诊断" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 422 "$code" "编辑病历时改选其他医生客户返回 422"
assert_file_contains "$TEST_DIR/record_cross_patient_edit.out" "所选客户不存在、不属于当前医生或已停用" "编辑病历跨医生客户被拒绝"
code="$(get "$D1_JAR" "/doctor/records/1/edit" "$TEST_DIR/record1_after.cross.edit.html")"
assert_file_contains "$TEST_DIR/record1_after.cross.edit.html" "value=\"1\" selected>王芳" "原病历 1 的客户仍为王芳（未被篡改）"

code="$(get "$D1_JAR" "/doctor/records/$NEW_RECORD_ID/edit" "$TEST_DIR/record_edit.html")"
assert_status 200 "$code" "编辑病历表单可访问"
assert_file_contains "$TEST_DIR/record_edit.html" "测试诊断" "编辑病历回填诊断"
assert_file_contains "$TEST_DIR/record_edit.html" "value=\"$NEW_PATIENT_ID\" selected" "编辑病历回填客户"
code="$(post_form "$D1_JAR" "/doctor/records/$NEW_RECORD_ID/edit" "$TEST_DIR/record_update.out" \
  --data-urlencode "_csrf=$D1_CSRF" --data-urlencode "patientId=$NEW_PATIENT_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=测试主诉更新" \
  --data-urlencode "diagnosis=测试诊断更新" --data-urlencode "prescription=测试处方更新" \
  --data-urlencode "notes=测试医嘱更新")"
assert_status 303 "$code" "编辑病历成功返回 303"
code="$(get "$D1_JAR" "/doctor/records" "$TEST_DIR/record_updated.html")"
assert_file_contains "$TEST_DIR/record_updated.html" "病历已更新" "编辑病历成功提示"
code="$(get_query "$D1_JAR" "/doctor/records" "测试诊断更新" "$TEST_DIR/record_updated_search.html")"
assert_file_contains "$TEST_DIR/record_updated_search.html" "测试主诉更新" "病历更新后的主诉已保存"
assert_file_contains "$TEST_DIR/record_updated_search.html" "测试处方更新" "病历更新后的处方已保存"
assert_file_contains "$TEST_DIR/record_updated_search.html" "测试医嘱更新" "病历更新后的医嘱已保存"

code="$(post_form "$D1_JAR" "/doctor/records/$NEW_RECORD_ID/delete" "$TEST_DIR/record_delete.out" --data-urlencode "_csrf=$D1_CSRF")"
assert_status 303 "$code" "删除病历成功返回 303"
code="$(get "$D1_JAR" "/doctor/records" "$TEST_DIR/record_deleted.html")"
assert_file_contains "$TEST_DIR/record_deleted.html" "病历已删除" "删除病历成功提示"
code="$(get_query "$D1_JAR" "/doctor/records" "测试诊断更新" "$TEST_DIR/record_deleted_search.html")"
assert_file_contains "$TEST_DIR/record_deleted_search.html" "没有找到符合条件的病历" "删除后检索不到该病历"

code="$(post_form "$D1_JAR" "/doctor/patients/$NEW_PATIENT_ID/delete" "$TEST_DIR/patient_delete.out" --data-urlencode "_csrf=$D1_CSRF")"
assert_status 303 "$code" "病历删除后删除客户成功返回 303"
code="$(get "$D1_JAR" "/doctor/patients" "$TEST_DIR/patient_deleted.html")"
assert_file_contains "$TEST_DIR/patient_deleted.html" "已删除客户“测试客户改”" "删除客户成功提示"
assert_file_contains "$TEST_DIR/patient_deleted.html" "共 2 位客户" "删除后客户数恢复为 2"
code="$(get_query "$D1_JAR" "/doctor/patients" "测试客户改" "$TEST_DIR/patient_deleted_search.html")"
assert_file_contains "$TEST_DIR/patient_deleted_search.html" "没有找到符合条件的客户" "删除后检索不到该客户"

# doctor10：停用客户不能用于新增/编辑病历
D10_JAR="$TEST_DIR/d10.cookies"
code="$(run_login "$BASE" "$D10_JAR" doctor10 Doctor@12345 "$TEST_DIR/d10login")"
assert_status 303 "$code" "种子医生 doctor10 登录成功"
code="$(get "$D10_JAR" "/doctor/patients" "$TEST_DIR/d10_patients.html")"
assert_status 200 "$code" "doctor10 客户列表可访问"
assert_file_contains "$TEST_DIR/d10_patients.html" "沈默" "doctor10 可见正常客户沈默"
assert_file_contains "$TEST_DIR/d10_patients.html" "测试停用客户" "doctor10 可见已停用客户"
assert_file_contains "$TEST_DIR/d10_patients.html" "badge-off" "客户列表显示停用状态"
D10_CSRF="$(csrf_from "$TEST_DIR/d10_patients.html")"
code="$(get_query "$D10_JAR" "/doctor/patients" "测试停用客户" "$TEST_DIR/d10_inactive_search.html")"
INACTIVE_PATIENT_ID="$(extract_edit_id "$TEST_DIR/d10_inactive_search.html" "/doctor/patients")"
need_id "$INACTIVE_PATIENT_ID" "解析停用客户 ID"
code="$(get_query "$D10_JAR" "/doctor/patients" "沈默" "$TEST_DIR/d10_active_search.html")"
ACTIVE_PATIENT10_ID="$(extract_edit_id "$TEST_DIR/d10_active_search.html" "/doctor/patients")"
need_id "$ACTIVE_PATIENT10_ID" "解析 doctor10 正常客户 ID"

code="$(get "$D10_JAR" "/doctor/records/new" "$TEST_DIR/d10_record_new.html")"
assert_status 200 "$code" "doctor10 新增病历表单可访问"
assert_file_contains "$TEST_DIR/d10_record_new.html" "沈默" "病历客户下拉包含正常客户沈默"
assert_file_not_contains "$TEST_DIR/d10_record_new.html" "测试停用客户" "病历客户下拉不包含停用客户"
assert_file_not_contains "$TEST_DIR/d10_record_new.html" "赵敏" "病历客户下拉不包含其他医生客户"
code="$(post_form "$D10_JAR" "/doctor/records/new" "$TEST_DIR/d10_inactive_record.out" \
  --data-urlencode "_csrf=$D10_CSRF" --data-urlencode "patientId=$INACTIVE_PATIENT_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=停用客户主诉" \
  --data-urlencode "diagnosis=停用客户诊断" --data-urlencode "prescription=" \
  --data-urlencode "notes=保留停用备注")"
assert_status 422 "$code" "用停用客户新增病历返回 422"
assert_file_contains "$TEST_DIR/d10_inactive_record.out" "所选客户不存在、不属于当前医生或已停用" "停用客户新增病历被明确拒绝"
assert_file_contains "$TEST_DIR/d10_inactive_record.out" "保留停用备注" "停用客户校验失败保留原输入"

code="$(post_form "$D10_JAR" "/doctor/records/new" "$TEST_DIR/d10_record_create.out" \
  --data-urlencode "_csrf=$D10_CSRF" --data-urlencode "patientId=$ACTIVE_PATIENT10_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=可编辑主诉" \
  --data-urlencode "diagnosis=可编辑诊断" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 303 "$code" "doctor10 为正常客户新增病历成功"
code="$(get_query "$D10_JAR" "/doctor/records" "可编辑诊断" "$TEST_DIR/d10_record_search.html")"
D10_RECORD_ID="$(extract_edit_id "$TEST_DIR/d10_record_search.html" "/doctor/records")"
need_id "$D10_RECORD_ID" "解析 doctor10 新建病历 ID"
code="$(post_form "$D10_JAR" "/doctor/patients/$ACTIVE_PATIENT10_ID/edit" "$TEST_DIR/d10_patient_disable.out" \
  --data-urlencode "_csrf=$D10_CSRF" --data-urlencode "name=沈默" \
  --data-urlencode "gender=男" --data-urlencode "birthDate=1990-05-02" \
  --data-urlencode "phone=13900000012" --data-urlencode "address=安宁市静安巷8号" \
  --data-urlencode "active=0")"
assert_status 303 "$code" "doctor10 将客户沈默改为停用返回 303"
code="$(get "$D10_JAR" "/doctor/records/$D10_RECORD_ID/edit" "$TEST_DIR/d10_record_edit_inactive.html")"
assert_status 200 "$code" "客户停用后原病历编辑页仍可查看"
assert_file_contains "$TEST_DIR/d10_record_edit_inactive.html" "原先关联的客户已停用" "编辑病历提示原客户已停用"
code="$(post_form "$D10_JAR" "/doctor/records/$D10_RECORD_ID/edit" "$TEST_DIR/d10_record_edit_inactive.out" \
  --data-urlencode "_csrf=$D10_CSRF" --data-urlencode "patientId=$ACTIVE_PATIENT10_ID" \
  --data-urlencode "visitDate=$TODAY" --data-urlencode "chiefComplaint=可编辑主诉" \
  --data-urlencode "diagnosis=保留编辑诊断" --data-urlencode "prescription=" --data-urlencode "notes=")"
assert_status 422 "$code" "编辑病历时保留停用客户返回 422"
assert_file_contains "$TEST_DIR/d10_record_edit_inactive.out" "所选客户不存在、不属于当前医生或已停用" "编辑病历时校验客户有效状态"
assert_file_contains "$TEST_DIR/d10_record_edit_inactive.out" "保留编辑诊断" "编辑病历有效状态校验保留原输入"

code="$(post_form "$D10_JAR" "/doctor/patients/$ACTIVE_PATIENT10_ID/edit" "$TEST_DIR/d10_patient_restore.out" \
  --data-urlencode "_csrf=$D10_CSRF" --data-urlencode "name=沈默" \
  --data-urlencode "gender=男" --data-urlencode "birthDate=1990-05-02" \
  --data-urlencode "phone=13900000012" --data-urlencode "address=安宁市静安巷8号" \
  --data-urlencode "active=1")"
assert_status 303 "$code" "doctor10 恢复客户沈默为正常返回 303"
code="$(post_form "$D10_JAR" "/doctor/records/$D10_RECORD_ID/delete" "$TEST_DIR/d10_record_delete.out" --data-urlencode "_csrf=$D10_CSRF")"
assert_status 303 "$code" "doctor10 删除测试病历成功"
code="$(get_query "$D10_JAR" "/doctor/records" "可编辑诊断" "$TEST_DIR/d10_record_cleaned.html")"
assert_file_contains "$TEST_DIR/d10_record_cleaned.html" "没有找到符合条件的病历" "doctor10 测试病历已清理"

# 退出与 CSRF
code="$(post_form "$D2B_JAR" "/logout" "$TEST_DIR/d2b_logout_nocsrf.out" \
  --data-urlencode "username=doctor2")"
assert_status 403 "$code" "退出登录缺失 CSRF 返回 403"
assert_file_contains "$TEST_DIR/d2b_logout_nocsrf.out" "安全校验失败" "退出登录缺失 CSRF 有提示"
code="$(post_form "$D2B_JAR" "/logout" "$TEST_DIR/d2b_logout.out" --data-urlencode "_csrf=$D2B_CSRF")"
assert_status 303 "$code" "doctor2 携带 CSRF 退出登录成功"
code="$(get "$D2B_JAR" "/doctor/patients" "$TEST_DIR/d2b_after_logout.html")"
assert_status 303 "$code" "doctor2 退出后旧会话不可继续访问"
code="$(post_form "$D1_JAR" "/logout" "$TEST_DIR/d1_logout.out" --data-urlencode "_csrf=$D1_CSRF")"
assert_status 303 "$code" "doctor1 退出登录成功"

echo "=== [5] 重启持久化、种子不覆盖/不重复与服务器端会话过期 ==="
# 管理员会话仍在 server1 上有效；修改、删除种子药品并新增持久化标记药品
code="$(get "$ADMIN_JAR" "/admin/medicines/1/edit" "$TEST_DIR/seed_med1_edit.html")"
assert_status 200 "$code" "重启前可编辑种子药品 1"
assert_file_contains "$TEST_DIR/seed_med1_edit.html" "value=\"阿莫西林胶囊\"" "种子药品 1 名称正确"
assert_file_contains "$TEST_DIR/seed_med1_edit.html" "value=\"18.50\"" "种子药品 1 初始价格正确"
code="$(post_form "$ADMIN_JAR" "/admin/medicines/1/edit" "$TEST_DIR/seed_med1_update.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=阿莫西林胶囊" \
  --data-urlencode "category=抗生素" --data-urlencode "specification=0.25g*24粒" \
  --data-urlencode "unit=盒" --data-urlencode "stock=120" \
  --data-urlencode "price=19.99" --data-urlencode "manufacturer=安宁制药")"
assert_status 303 "$code" "重启前修改种子药品价格成功"
code="$(get "$ADMIN_JAR" "/admin/medicines" "$TEST_DIR/seed_med1_updated.html")"
assert_file_contains "$TEST_DIR/seed_med1_updated.html" "药品信息已更新" "重启前修改药品成功提示"
code="$(get_query "$ADMIN_JAR" "/admin/medicines" "医用退热贴" "$TEST_DIR/seed_med_delete_search.html")"
SEED_DELETE_MED_ID="$(extract_edit_id "$TEST_DIR/seed_med_delete_search.html" "/admin/medicines")"
need_id "$SEED_DELETE_MED_ID" "解析待删除种子药品 ID"
code="$(post_form "$ADMIN_JAR" "/admin/medicines/$SEED_DELETE_MED_ID/delete" "$TEST_DIR/seed_med_delete.out" --data-urlencode "_csrf=$ADMIN_CSRF")"
assert_status 303 "$code" "重启前删除种子药品成功"
code="$(post_form "$ADMIN_JAR" "/admin/medicines/new" "$TEST_DIR/marker_create.out" \
  --data-urlencode "_csrf=$ADMIN_CSRF" --data-urlencode "name=重启保留药品" \
  --data-urlencode "category=持久化类别" --data-urlencode "specification=1片" \
  --data-urlencode "unit=盒" --data-urlencode "stock=7" \
  --data-urlencode "price=1.23" --data-urlencode "manufacturer=持久化药厂")"
assert_status 303 "$code" "重启前新增持久化标记药品成功"
code="$(get "$ADMIN_JAR" "/admin/medicines" "$TEST_DIR/before_restart_meds.html")"
assert_file_contains "$TEST_DIR/before_restart_meds.html" "重启保留药品" "重启前标记药品存在"
assert_file_contains "$TEST_DIR/before_restart_meds.html" "共 12 种药品" "重启前药品数（12-1+1）为 12"
assert_file_not_contains "$TEST_DIR/before_restart_meds.html" "医用退热贴" "重启前种子药品已删除"

stop_server "$PID1"
PID1=""
sleep 0.4
CLINIC_SESSION_SECONDS=5 bash "$ROOT/run.sh" --port "$PORT2" --db "$DB" >"$TEST_DIR/server2.log" 2>&1 &
PID2=$!
wait_health "$PORT2" "$PID2" "$TEST_DIR/server2.log"
BASE="http://127.0.0.1:$PORT2"

run_dbchecks "$TEST_DIR/dbchecks2.log"

ADMIN2_JAR="$TEST_DIR/admin2.cookies"
code="$(run_login "$BASE" "$ADMIN2_JAR" admin Admin@12345 "$TEST_DIR/admin2login")"
assert_status 303 "$code" "重启后可正常登录"
assert_eq "/admin/doctors" "$(location_from "$TEST_DIR/admin2login_post.headers")" "重启后登录跳转正确"
code="$(get "$ADMIN2_JAR" "/admin/medicines" "$TEST_DIR/after_restart_meds.html")"
assert_status 200 "$code" "重启后药品列表可访问"
assert_file_contains "$TEST_DIR/after_restart_meds.html" "重启保留药品" "重启后新增的标记药品仍存在"
assert_file_contains "$TEST_DIR/after_restart_meds.html" "持久化药厂" "重启后标记药品字段保留"
assert_file_contains "$TEST_DIR/after_restart_meds.html" "共 12 种药品" "重启后未重复写入种子数据"
assert_file_not_contains "$TEST_DIR/after_restart_meds.html" "医用退热贴" "重启后已删除的种子药品未被恢复"
code="$(get_query "$ADMIN2_JAR" "/admin/medicines" "阿莫西林胶囊" "$TEST_DIR/after_restart_seed1.html")"
assert_file_contains "$TEST_DIR/after_restart_seed1.html" "¥19.99" "重启后种子药品的价格修改仍保留"
assert_file_not_contains "$TEST_DIR/after_restart_seed1.html" "¥18.50" "重启后种子药品旧价格未覆盖修改"

EXPIRE_JAR="$TEST_DIR/expire.cookies"
: > "$EXPIRE_JAR"
code="$(curl -sS -c "$EXPIRE_JAR" -D "$TEST_DIR/expire_login.headers" -o "$TEST_DIR/expire_login.html" -w '%{http_code}' "$BASE/login")"
assert_status 200 "$code" "短会话测试登录页可访问"
cookie="$(set_cookie_from "$TEST_DIR/expire_login.headers")"
assert_text_contains "$cookie" "Max-Age=5" "短会话 Cookie 的有效期可通过环境变量配置"
EXPIRE_CSRF="$(csrf_from "$TEST_DIR/expire_login.html")"
code="$(curl -sS -b "$EXPIRE_JAR" -c "$EXPIRE_JAR" -X POST -D "$TEST_DIR/expire_post.headers" -o "$TEST_DIR/expire_post.html" -w '%{http_code}' "$BASE/login" \
  --data-urlencode "_csrf=$EXPIRE_CSRF" --data-urlencode "username=admin" --data-urlencode "password=Admin@12345")"
assert_status 303 "$code" "短会话管理员登录成功"
SID="$(awk '$6 == "CLINIC_SESSION" { print $7 }' "$EXPIRE_JAR" | tail -n 1)"
if [[ -z "$SID" ]]; then fail "无法从 Cookie 文件解析会话 ID"; fi
code="$(curl -sS -b "$EXPIRE_JAR" -o "$TEST_DIR/expire_before.html" -w '%{http_code}' "$BASE/admin/medicines")"
assert_status 200 "$code" "会话到期前可访问业务页"
sleep 6
code="$(curl -sS -H "Cookie: CLINIC_SESSION=$SID" -D "$TEST_DIR/expire_after.headers" -o "$TEST_DIR/expire_after.html" -w '%{http_code}' "$BASE/admin/medicines")"
assert_status 303 "$code" "会话到期后（即使强制携带旧 Cookie）被服务端拒绝"
assert_eq "/login" "$(location_from "$TEST_DIR/expire_after.headers")" "会话到期后重定向登录页"

stop_server "$PID2"
PID2=""

echo
echo "=============================================="
echo "全部测试通过：$PASS 项断言/检查"
if [[ "${KEEP_TEST_TMP:-0}" == "1" ]]; then
  echo "临时数据库：$DB（KEEP_TEST_TMP=1，已保留）"
else
  echo "临时数据库：$DB（已随临时目录清理）"
fi
echo "=============================================="
