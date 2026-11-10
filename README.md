# QR 接收端（qrcode-receiver）

录屏扫码接收端：按全局快捷键截取屏幕，识别屏幕上的分片二维码，按协议组包、zstd 解压，最终还原为文本或文件。

接收链路可概括为：**扫码 → 组包 → 解压 → 还原**。

## 功能

- 全局快捷键触发，无需切换窗口：
  - `Ctrl+Alt+Q` 开始 / 停止连续扫码
  - `Ctrl+Alt+R` 立即扫描一次
  - `Esc` 停止连续扫码
- 多显示器逐屏识别；可用 `--region` 限定扫描区域
- 同一画面有多个二维码时全部识别
- 允许重复帧、乱序帧；按帧序号去重，按总帧数与长度校验判断齐套
- 文本按 META 声明的编码（默认 UTF-8）显示并保存
- 文件按 META 中的文件名保存；自动清理路径穿越字符，重名自动追加序号
- 离线能力：`--image` 直接解码图片，`--once` 单次截屏后退出

## 协议

### META 帧（元信息）

```
M|t=text|zstd=1|r=<原始长度>|z=<压缩长度>|n=<总帧数>|enc=UTF-8|name=<文件名>\n<压缩数据>
```

- 以 `M` 开头；头部是 UTF-8 文本，属性用 `|` 分隔，形式为 `key=value`
- `n=1` 时，整段压缩数据紧跟头部（换行后，或直接拼接）；接收端按末尾 `z` 字节截取
- `n>1` 时，META 只携带头部，数据由后续数据帧承载

| 键 | 含义 | 说明 |
| --- | --- | --- |
| `t` | 类型 | `text` 或 `file`，必填 |
| `zstd` | 是否 zstd 压缩 | `1`/`0`，缺省为 `1` |
| `r` | 原始长度 | 解压后字节数 |
| `z` | 压缩长度 | 组包后压缩流字节数 |
| `n` | 总帧数 | 含 META 在内的总帧数 |
| `enc` | 文本编码 | 缺省 `UTF-8` |
| `name` | 文件名 | `t=file` 时使用 |

### 数据帧

```
D|序号|总帧数|<载荷>
```

- 序号从 `1` 开始
- 载荷是压缩流的一段原始字节，可以包含 `|` 或任意二进制内容
- 接收端按序号去重收集；缺失的序号会继续等待

### 校验规则

1. 全部 `1..n` 数据帧到齐后，按序号拼接为一条压缩流
2. 拼接长度必须等于 `z`
3. zstd 解压后的长度必须等于 `r`
4. 校验通过后按 `t` 还原：文本显示/导出，文件写入输出目录

二维码内容应以 byte 模式承载原始字节（不要额外做 Base64）。接收端优先读取 ZXing 的 `BYTE_SEGMENTS`，确保二进制载荷逐字节还原。

## 构建

需要 JDK 17 及以上。

```bash
./mvnw test
./mvnw package
```

产物：`target/qrcode-receiver.jar`（含依赖的可执行 fat jar）。

## 运行

```bash
java -jar target/qrcode-receiver.jar
```

启动后会出现接收窗口，默认注册全局快捷键，等待屏幕上的二维码。

### 命令行选项

```bash
java -jar target/qrcode-receiver.jar --help
```

| 选项 | 说明 |
| --- | --- |
| `--out <目录>` | 输出目录，默认 `./received` |
| `--interval <毫秒>` | 连续扫码间隔，默认 800，范围 100–60000 |
| `--region <x,y,w,h>` | 只扫描指定屏幕区域 |
| `--once` | 截屏一次后退出，不启动界面与快捷键 |
| `--image <文件>` | 从图片解码，可重复指定；指定后不启动界面 |
| `--no-hotkey` | 不注册全局快捷键 |
| `-h`, `--help` | 显示帮助 |

### 示例

离线解码多帧（顺序可以打乱）：

```bash
java -jar target/qrcode-receiver.jar \
  --image frame1.png --image frame4.png --image frame2.png --image frame3.png \
  --out ./received
```

单次截屏自检：

```bash
java -jar target/qrcode-receiver.jar --once
```

## macOS 权限

首次使用需要在“系统设置 → 隐私与安全性”中为终端 / Java 授权：

- **屏幕录制**：截屏扫码需要
- **辅助功能**（部分系统还需要“输入监控”）：全局快捷键需要

若全局快捷键注册失败，窗口按钮仍可正常使用。

## 目录结构

```
src/main/java/com/lxy/qrcodereceiver/
├── Main.java               入口（GUI / --once / --image）
├── cli/Options.java        命令行参数
├── protocol/               META/D 帧解析
├── core/                   组包状态机、zstd 解压、还原
├── capture/                截屏、二维码识别
├── service/                连续扫码服务、结果落盘
├── hotkey/                 全局快捷键
└── ui/                     Swing 接收窗口
```

## 说明

- 同一时刻只维护一次传输；收到签名不同的新 META 会重置会话
- 数据帧先于 META 到达时会被忽略
- 文本内容会同时写入输出目录，便于追溯
