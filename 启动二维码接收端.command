#!/bin/zsh
# 双击启动二维码接收端。日志同时写入 received/qr-receiver.log。

SCRIPT_PATH="$0"
while [ -L "$SCRIPT_PATH" ]; do
  LINK="$(readlink "$SCRIPT_PATH")"
  case "$LINK" in
    /*) SCRIPT_PATH="$LINK" ;;
    *) SCRIPT_PATH="$(cd "$(dirname "$SCRIPT_PATH")" && pwd)/$LINK" ;;
  esac
done
SCRIPT_DIR="$(cd "$(dirname "$SCRIPT_PATH")" && pwd)"
cd "$SCRIPT_DIR" || exit 1

JAVA_HOME_DETECTED="$(/usr/libexec/java_home 2>/dev/null || true)"
if [ -n "$JAVA_HOME_DETECTED" ]; then
  export JAVA_HOME="$JAVA_HOME_DETECTED"
fi

# 发布包：jar 与脚本放在同一目录；源码仓库：jar 在 target/ 下，缺失时自动打包。
JAR="$SCRIPT_DIR/qrcode-receiver.jar"
if [ ! -f "$JAR" ]; then
  JAR="$SCRIPT_DIR/target/qrcode-receiver.jar"
fi
if [ ! -f "$JAR" ] && [ -x "$SCRIPT_DIR/mvnw" ]; then
  echo "首次启动，正在构建程序..."
  ( cd "$SCRIPT_DIR" && ./mvnw -q -DskipTests package ) || {
    osascript -e 'display alert "启动失败" message "构建失败，请在终端查看错误。"' >/dev/null 2>&1
    exit 1
  }
  JAR="$SCRIPT_DIR/target/qrcode-receiver.jar"
fi
if [ ! -f "$JAR" ]; then
  osascript -e 'display alert "启动失败" message "未找到 qrcode-receiver.jar，请把压缩包完整解压后重试。"' >/dev/null 2>&1
  exit 1
fi

JAVA_BIN="${JAVA_HOME:-}/bin/java"
if [ ! -x "$JAVA_BIN" ]; then
  JAVA_BIN="$(command -v java 2>/dev/null || true)"
fi
if [ -z "$JAVA_BIN" ] || [ ! -x "$JAVA_BIN" ]; then
  osascript -e 'display alert "启动失败" message "未找到 Java 17 或更高版本，请先安装 JDK（https://adoptium.net）。"' >/dev/null 2>&1
  exit 1
fi

cd "$SCRIPT_DIR" || exit 1
exec "$JAVA_BIN" -jar "$JAR" "$@"
