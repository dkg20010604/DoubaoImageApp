# 通画 · AI 改图

一个 Android 原生的 AI 改图 App：选一张（或多张）图片 → 用自然语言描述怎么改 → 由大模型生成候选提示词 → 调用生图模型出图 → 自动存进相册。

采用 **BYOK（自带密钥）** 模式，API Key 用 Android Keystore 的 AES-GCM 加密后只存本机，不上传、不打印到日志；App 本身不提供任何后端服务。

---

## 功能

### 三种编辑模式（左上角 ☰ 抽屉切换，切换会清空当前编辑）

| 模式 | 说明 |
|---|---|
| **单图修改**（默认） | 选 1 张图，裁切/旋转后写一句修改要求，直接出图 |
| **遮罩修改** | 在图上拖一个矩形框，只有框内会被修改，框外严格保持不变；基于 Seedream 5.0 Pro/Flash 的 `<bbox>` 交互编辑能力，坐标按 0–999 归一化 |
| **多图修改** | 最多 6 张（1 主图 + 5 参考图），**第 1 张强制为主图**、不可删不可调序（可单独更换）；参考图可删除、可裁切、可设用途标签 |

### 多图模式细节
- **选图**：加参考图走应用内相册多选（申请照片权限后可列出媒体库全部照片），不依赖系统 Photo Picker 的部分照片子集；所有外部图片先复制到应用私有缓存，缩略图、裁切、上传都不受临时 Uri 授权失效影响。
- **更换主图**：「更换主图」走相册单选，只换第 1 张，参考图、用途标签、描述与出图比例全部保留；拍照结果在多图模式下同样作为新主图。
- **内联大图**：点缩略图即在下方切换当前选中图片，点这张大图**直接进裁切页**；主图与参考图的裁切状态互相隔离。
- **用途标签**：每张参考图可选「自动 / 元素·服装 / 风格 / 配色 / 背景 / 姿势·构图」并填补充说明，生成时按标签逐张点名（如「让图 1 的主体使用图 2 的黑色连衣裙」）。默认「自动」时提示词与旧版完全一致。
- **出图比例预设**：候选页可选 **原图 / 1:1 / 4:3 / 3:4 / 16:9 / 9:16**，默认原图；只改请求里的 `size`，参考图仍按原比例上传，构图交给模型自己适应。
- 张数按所选模型的 `maxImages` 二次截断；多图强制 JPEG、关闭透明背景。

### 流程与能力
- 提示词增强：默认用增强模型（DeepSeek V4.1 Flash，支持读图）把一句口语变成 N 条候选提示词；抽屉里的 **「跳过提示词增强」** 开启后不访问增强模型，原文直接进入选生图模型阶段。
- 增强通道可切换 DeepSeek 官方 / OpenCode Go，也可在设置页配置**任意 OpenAI 兼容端点**（baseUrl、模型名、Key）。
- 生图模型自选，两个 provider 共 8 个档位：百炼 Qwen（3.0 Pro / 3.0 / 2.1 Turbo 默认 / 2.1 Pro）与火山方舟 Seedream（4.0 / 5.0 Pro / 5.0 Flash / 5.5）。
- 输入图支持 JPG / PNG / WebP / HEIC；含 EXIF 方向校正、按模型像素/比例区间与 16 对齐的出图尺寸规划、透明背景按输入图格式门控。
- 生成成功后自动写入相册（可关），也可手动「保存到相册」；支持从其它 App **分享 / 用本 App 打开**一张图片直接进入流程。
- 竖屏锁定；相机拍照是可选能力（走系统相机，不声明 CAMERA 权限）。

---

## 快速开始

### 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 21（本机 `D:\Android\jdk-21`） |
| Android SDK | platform android-36、build-tools 36.0.0、platform-tools |
| Gradle | 9.1.0（wrapper 自带） |
| AGP / Kotlin | 9.0.1 / 2.3.20 |
| Compose BOM | 2026.03.01 |
| minSdk / targetSdk / compileSdk | 26 / 36 / 36 |

本机完整环境（含国内镜像、环境变量、缓存重定向到 D 盘）见 [`docs/构建环境.md`](docs/构建环境.md)。

### 构建

在 `F:\DoubaoImageApp` 下：

```bash
./gradlew :app:assembleDebug      # 调试包 → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease    # 发布包（R8 + 资源压缩，当前用 debug 签名）
./gradlew :app:testDebugUnitTest  # 本地单元测试（141 例）
./gradlew :app:installDebug       # 装到已连接的真机/模拟器
```

仓库已配置阿里云镜像优先、官方源回退，离线构建可用 `--offline`。

### 安装到设备

真机（adb 在 `D:\Android\Sdk\platform-tools\adb`）：

```bash
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

MuMu Player 12 的 adb 端口通常不通，可走共享文件夹 + `MuMuManager.exe sh -v 0 -c` 在设备内 `pm install`；注意共享目录同名文件有缓存，**每次装新包要用新文件名**。

### 首次配置

打开右上角「设置」：

1. **API 密钥**：填「千问Key」（默认生图 provider，百炼 DashScope）；用 Seedream 系列或方舟增强通道时再填「豆包Key」。Key 仅存本机且加密。
2. **生图模型**：选一个默认模型（默认 `qwen-image-2.1-turbo`）。
3. **增强模型 / 自定义增强模型**、**候选条数**（默认 3）、**输出**（自动保存到相册，默认开）。
4. 「连接测试」可逐项确认 Key 与模型是否可用。

---

## 代码结构

```
app/src/main/kotlin/com/doubao/imageapp/
├── MainActivity.kt / Navigation.kt        # 入口与导航
├── core/
│   ├── image/                            # 尺寸规划、归一化、提示词拼装（纯逻辑，可单测）
│   │   ├── MultiImagePrompt.kt           # 多参考图逐张点名 + 用途标签
│   │   ├── RegionEditPrompt.kt           # <bbox> 框选 prompt
│   │   └── ResizePlanner / ImageNormalizer / SizeSpec / ArkInputValidator
│   └── media/                            # 裁切渲染、输入格式判定、MediaStore 保存
├── data/
│   ├── api/                              # Ark / Qwen 客户端、生图路由、提示词增强、错误提示
│   ├── model/                            # 模型能力注册表、出图比例预设
│   └── settings/                         # AppSettings、Keystore 加密、风格预设
└── ui/
    ├── flow/                             # 流程 ViewModel、各步骤页面、裁切页、框选页
    ├── main/                             # 抽屉外壳、相册
    └── theme/
```

架构上，尺寸/提示词/门控等规则放在 `core/image` 纯 Kotlin 逻辑里并由单测覆盖；`FlowViewModel` 持有 `FlowUiState`（`FlowStep` + `EditMode`），UI 用 Jetpack Compose / Material3 渲染。

---

## 文档

| 文档 | 内容 |
|---|---|
| [`docs/可行性分析.md`](docs/可行性分析.md) | 需求拆解、技术事实核查、架构与风险 |
| [`docs/接口契约.md`](docs/接口契约.md) | 核心图像层 / 数据层 / UI 层的接口约定 |
| [`docs/生图能力对比.md`](docs/生图能力对比.md) | Seedream vs Qwen-Image 的能力与 API 差异 |
| [`docs/生图调用参数核查.md`](docs/生图调用参数核查.md) | 对照官方文档的参数核查与**逐次改动记录**（§10–§12 为近期功能） |
| [`docs/遮罩修改实现.md`](docs/遮罩修改实现.md) | 框选区域编辑的实现与坐标口径 |
| [`docs/构建环境.md`](docs/构建环境.md) | 本机编译环境、环境变量、常用命令 |

应用图标位于 `docs/icons/`。实测截图（多图交互、真机）未纳入本仓库。

---

## 已知限制

- **出图比例是「请求期望值」**：Qwen-Image-Edit / Seedream 这类编辑模型常以输入图比例为基准，`size` 不保证 100% 生效，最终比例可能被模型按参考图拉回。
- 比例预设是流程内选项，从候选页返回会重置为「原图」，未持久化。
- 多图模式的大图区固定高度、Fit 显示，超长条图会留黑边（不变形、不裁剪）。
- 遮罩修改依赖 Seedream 5.0 Pro/Flash 的交互编辑能力，Qwen 与 4.x 不支持。
- release 包当前仍用 debug 签名，正式分发前需换成自己的 keystore。
