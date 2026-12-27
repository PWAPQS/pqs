#!/usr/bin/env bash
# 个人诊所管理系统：下载依赖 -> javac --release 11 编译 -> 启动 JDK HttpServer
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
DEPS_DIR="$SCRIPT_DIR/.deps"
BUILD_DIR="$SCRIPT_DIR/build"
MAVEN_BASE="${MAVEN_CENTRAL_BASE:-https://repo1.maven.org/maven2}"

SQLITE_VERSION="3.50.3.0"
SLF4J_VERSION="1.7.36"
SQLITE_JAR="sqlite-jdbc-${SQLITE_VERSION}.jar"
SLF4J_JAR="slf4j-api-${SLF4J_VERSION}.jar"
SQLITE_URL="${MAVEN_BASE}/org/xerial/sqlite-jdbc/${SQLITE_VERSION}/${SQLITE_JAR}"
SLF4J_URL="${MAVEN_BASE}/org/slf4j/slf4j-api/${SLF4J_VERSION}/${SLF4J_JAR}"
SQLITE_SHA1="220f0cdfe9c5b97926a417fa11848ce8817d2135"
SLF4J_SHA1="6c62681a2f655b49963a5983b8b0950a6120ae14"

usage() {
  cat <<'EOF'
用法：bash run.sh [选项]

选项：
  --port PORT              监听端口，默认 8080（也可用环境变量 CLINIC_PORT）
  --db PATH                SQLite 数据库文件路径，默认 data/clinic.db（也可用环境变量 CLINIC_DB）
  --session-seconds N      会话有效期（秒），默认 28800（也可用环境变量 CLINIC_SESSION_SECONDS）
  --build-only             仅下载依赖并编译，不启动服务
  -h, --help               显示本帮助

示例：
  bash run.sh
  bash run.sh --port 18080 --db build/demo.db
  CLINIC_PORT=18080 CLINIC_DB=/home/p/pqs/build/demo.db bash run.sh
EOF
}

sha1_of() {
  if command -v sha1sum >/dev/null 2>&1; then
    sha1sum "$1" | awk '{print $1}'
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 1 "$1" | awk '{print $1}'
  else
    echo ""
  fi
}

download_dep() {
  local name="$1" url="$2" dest="$3" expected_sha1="$4"
  mkdir -p "$DEPS_DIR"

  if [[ -s "$dest" ]]; then
    local existing
    existing="$(sha1_of "$dest")"
    if [[ -z "$existing" || "$existing" == "$expected_sha1" ]]; then
      echo "[依赖] 使用已存在的 $name"
      return 0
    fi
    echo "[依赖] 现有 $name 校验和不匹配，尝试重新下载"
    rm -f -- "$dest"
  fi

  echo "[依赖] 下载 $name ..."
  local tmp="${dest}.part.$$"
  rm -f -- "$tmp"
  local ok=0
  if command -v curl >/dev/null 2>&1; then
    if curl -fsSL --retry 3 --connect-timeout 15 --max-time 180 --show-error -o "$tmp" "$url"; then ok=1; fi
  fi
  if [[ "$ok" -ne 1 ]] && command -v wget >/dev/null 2>&1; then
    if wget -q -O "$tmp" "$url"; then ok=1; fi
  fi

  if [[ "$ok" -ne 1 || ! -s "$tmp" ]]; then
    rm -f -- "$tmp"
    cat >&2 <<EOF
[错误] 无法下载依赖：$name
  下载地址：$url
请检查网络连接后重试，或手动下载文件到：
  $dest
并确认文件 SHA-1 为：$expected_sha1
如需使用镜像，可设置环境变量 MAVEN_CENTRAL_BASE 指向 Maven Central 镜像根地址，例如：
  MAVEN_CENTRAL_BASE=https://repo.maven.apache.org/maven2 bash run.sh
EOF
    exit 1
  fi

  local actual
  actual="$(sha1_of "$tmp")"
  if [[ -n "$actual" && "$actual" != "$expected_sha1" ]]; then
    rm -f -- "$tmp"
    echo "[错误] $name 下载文件校验失败（期望 $expected_sha1，实际 $actual）。请删除重试或手动下载。" >&2
    exit 1
  fi
  mv -- "$tmp" "$dest"
  echo "[依赖] 已保存到 $dest"
}

BUILD_ONLY=0
if [[ $# -gt 0 ]]; then
  for arg in "$@"; do
    case "$arg" in
      -h|--help) usage; exit 0 ;;
      --build-only) BUILD_ONLY=1 ;;
    esac
  done
fi

# 若未显式提供数据库参数，默认使用项目内 data/clinic.db
if [[ $BUILD_ONLY -eq 0 && -z "${CLINIC_DB:-}" ]]; then
  db_given=0
  for arg in "$@"; do
    case "$arg" in
      --db|--db=*) db_given=1 ;;
    esac
  done
  if [[ $db_given -eq 0 ]]; then
    set -- "$@" --db "$SCRIPT_DIR/data/clinic.db"
  fi
fi

SQLITE_PATH="$DEPS_DIR/$SQLITE_JAR"
SLF4J_PATH="$DEPS_DIR/$SLF4J_JAR"
download_dep "$SQLITE_JAR" "$SQLITE_URL" "$SQLITE_PATH" "$SQLITE_SHA1"
download_dep "$SLF4J_JAR" "$SLF4J_URL" "$SLF4J_PATH" "$SLF4J_SHA1"

CP="$SQLITE_PATH:$SLF4J_PATH"
mkdir -p "$BUILD_DIR"
find "$SCRIPT_DIR/src/main/java" -name '*.java' -print | sort > "$BUILD_DIR/sources.txt"
if [[ ! -s "$BUILD_DIR/sources.txt" ]]; then
  echo "[错误] 未找到 Java 源文件。" >&2
  exit 1
fi

rm -rf -- "$BUILD_DIR/classes"
mkdir -p "$BUILD_DIR/classes"
echo "[构建] javac --release 11 ..."
javac --release 11 -encoding UTF-8 -cp "$CP" -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"
cp -R "$SCRIPT_DIR/src/main/resources/." "$BUILD_DIR/classes/"

if [[ "$BUILD_ONLY" -eq 1 ]]; then
  echo "[构建] 完成：$BUILD_DIR/classes"
  exit 0
fi

echo "[启动] 正在启动个人诊所管理系统 ..."
exec java -Dfile.encoding=UTF-8 -cp "$BUILD_DIR/classes:$CP" clinic.Main "$@"
