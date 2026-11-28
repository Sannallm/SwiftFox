# SwiftFox 浏览器

**轻快 · 安全 · 为移动而生** — 一款为 Android 9+ 打造的 Chromium 内核浏览器。

SwiftFox 使用系统 Chromium（Android System WebView）作为网页渲染引擎，在其上实现了完整的浏览器产品层：多标签、下载、密码簿、安全引擎、翻译、开发者面板、主题与国际化。APK 体积约 6 MB，远低于 300 MB 的目标。

[English summary](#english)

---

## 功能

### 浏览体验
- **Chromium 内核**：真机渲染由系统 Chromium WebView 完成（Blink + V8），随系统 / Play 商店独立更新；应用内「设置 → 关于」可直接查看当前内核版本。
- **多标签**：底部标签按钮显示数量，标签管理页以卡片网格展示真实网页；切换时后台标签被冻结（`WebView.onPause()` + 暂停媒体），保持低内存占用。
- **新标签页**：仅保留 Logo、品牌名与搜索框的极简首页，自带深色适配；输入框自动识别网址或搜索词。
- **Edge 风格 UI**：顶部地址胶囊 + 返回 / 前进 / 主页 / 标签 / 菜单底栏，全部为原生控件。
- **桌面版网站**：一键切换桌面 UA 并重新加载。
- **页面缩放**、**页内查找**（高亮 + 上一个 / 下一个）、**分享**、**书签**、**历史记录**。
- **深色模式**：应用三态主题（跟随系统 / 浅色 / 深色）+ 网页算法深色渲染（WebView Force Dark / Algorithmic Darkening）。
- **旧网站兼容模式**：放宽混合内容策略、最小字号，提升老站点可用性。
- **全屏视频**：网页视频进入沉浸式全屏播放。
- **文件上传 / 摄像头 / 麦克风 / 定位**：完整的 WebView 权限桥接与运行时授权。

### 下载
- WebView 内任意下载自动接管，**多线程分段传输**（1–8 线程可调）。
- **断点续传**：分段进度实时写入 `.sfmeta`，暂停 / 进程被杀后可继续。
- 通知栏显示文件名、百分比、速度，支持暂停 / 继续 / 取消。
- **GitHub / raw.githubusercontent.com 加速**：自动尝试 `ghfast.top`、`ghproxy.net`、`gh-proxy.com` 镜像并回退直连。
- 保存到系统下载目录 `Download/SwiftFox`，也可在设置中通过 SAF 选择任意文件夹。
- 下载完成后可直接预览：图片（手势缩放）、视频 / 音频（进度条拖动）、APK / PDF / 压缩包交给系统处理。
- 支持 `blob:` / `data:` 资源下载。

### 密码簿
- 自动识别登录表单的用户名与密码，登录 / 注册提交后弹出保存提示，用户名与密码均可修改，密码支持眼睛图标显隐。
- 再次访问同一站点时检测登录表单，提示「填充并登录」，填充后自动提交。
- 存储格式为 SwiftFox 自有 **`.ozer`**：GZIP 压缩 → AES-256-GCM 加密，密钥由 **Android Keystore** 硬件保护且不可导出，AAD 绑定应用包名与设备 ANDROID_ID。文件离开本机或换机后无法解密。
- 密码簿页面支持查看、复制、删除，亮暗主题自适应。

### OzerBrowser S2 安全引擎
- 内置 100+ 品牌官网库（火绒、微信 / QQ、支付宝、淘宝、京东、OpenClaw、GitHub、Microsoft、Apple、Google、Steam 等），并支持从本仓库 `security/official_sites.json` 在线更新。
- 本地检测（零隐私上传）：
  - 品牌词出现在非官方域名中（`huorong-download.com`）
  - 拼写克隆（Levenshtein ≤ 2，如 `paypa1.com`）
  - 同形异义替换（`0/O`、`1/l`、`rn/m`、`vv/w`）
  - 官方域名前缀伪装（`qq.com.evil.cn`）
  - 可疑顶级域、Punycode、IP 直连、钓鱼关键词
  - 页面内容二次确认（密码表单 / 下载按钮）以降低误报
- 命中后在底部弹出警示面板：
  - 「您访问的网站可能伪造」
  - 「请您立刻停止访问，防止数据被盗 / 或者前往真正的官网」
  - 「前往官方网站」按钮 + 「仍然继续访问」
- 每日自动同步官网库；可完全关闭。

### 网页翻译
- 多语言（简繁中文、英、日、韩、法、德、西、俄、阿）整页翻译，保留页面结构与样式。
- 分批并发请求 + 内存 / 磁盘双层缓存，失败静默回退，不阻塞渲染。
- 支持一键恢复原文。

### 开发者面板
- 手机连接键盘按 **F12**（或 `Ctrl+I` / `Ctrl+J`）打开；也可从底部菜单进入。
- 独立页面展示：当前 URL、标题、User-Agent、实时 Console、网络请求、JavaScript 执行器。
- **完整 DevTools**：一键注入 [Eruda](https://github.com/liriliri/eruda)（MIT），在页面内提供 Elements / Console / Network / Sources 等面板。
- 支持桌面 Chrome `chrome://inspect` 远程调试（可在设置中关闭调试开关）。

### 国际化与设置
- 全局中英文切换（AppCompat per-app locales），所有界面文案、新标签页、安全警示均随语言变化，无遗漏。
- 搜索引擎：Bing（默认）、Google、百度、搜狗、DuckDuckGo、自定义模板。
- 下载目录、线程数、加速开关、通知开关、翻译目标语言、清除浏览数据、恢复默认设置。
- GitHub 更新检测：读取 Releases API，展示更新亮点，使用多线程 + 镜像加速下载 APK 并调起安装。

---

## 架构说明（重要）

| 需求 | 实现方式 |
| --- | --- |
| Chromium 内核 | 使用 Android System WebView（Chromium/Blink/V8），不打包、不分叉 Chromium 源码。这是 Android 上浏览器产品的标准做法：内核由系统 / 应用商店独立更新，始终为最新 Chromium，APK 也得以保持在 6 MB 级别。 |
| GPU / Vulkan 加速 | WebView 默认启用硬件加速；Vulkan / GPU 光栅化由 Chromium 与设备驱动决定，应用层无法强制开启。已在 Manifest 开启 `hardwareAccelerated`，并关闭不必要的自绘层。 |
| 内存 / 启动优化 | 标签冻结、`largeHeap=false`、延迟初始化、单 Activity、无图片资源依赖（字体图标）。 |
| 旧版 Chromium 兜底 | 不提供第二个内核二进制（体积与维护成本不可接受）。以「旧网站兼容模式」放宽策略并提供降级 UA，覆盖绝大多数老旧站点。 |
| F12 1:1 移植 | Android WebView 不提供可嵌入的原生 DevTools。SwiftFox 组合了：自研原生面板（Console / Network / JS 执行）+ Eruda 页内完整面板 + `chrome://inspect` 远程调试。 |
| 翻译引擎 | 轻量在线翻译接口 + 本地缓存，不内置离线大模型，保持安装包体积。 |

---

## 构建

环境：JDK 17、Android SDK 34、Gradle 8.7+。

```bash
# 生成签名（仓库中不包含密钥）
keytool -genkeypair -v -keystore app/swiftfox-release.jks \
  -storepass 123456 -keypass 123456 -alias swiftfox \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SwiftFox"

# 构建
gradle :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

也可以直接执行 `gradle :app:assembleDebug`。`local.properties` 中的 `sdk.dir` 需指向本机 Android SDK。

---

## 隐私

- 浏览记录、书签、密码、下载记录全部保存在本机。
- 安全引擎检测完全本地执行，不上传 URL 或页面内容。
- 翻译功能仅将待翻译文本发送至翻译服务。
- 应用不含统计 SDK、广告 SDK。

---

## 第三方组件

详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与应用内「设置 → 关于 → 开源许可」。

- AndroidX / Material Components — Apache-2.0
- Kotlin / kotlinx.coroutines — Apache-2.0
- Material Icons — Apache-2.0
- Eruda — MIT
- Chromium / Android WebView — BSD-3-Clause

---

## 许可

SwiftFox 源代码以 [Apache License 2.0](LICENSE) 发布。

Android、Chromium 是 Google LLC 的商标。本项目与 Google 无关联。

---

## English

SwiftFox is a lightweight Android browser built on the system Chromium engine (Android WebView). It ships multi-tab browsing with frozen background tabs, a multi-threaded resumable downloader with GitHub mirror acceleration, an AES-256-GCM + Android Keystore password vault (`.ozer` container), the local OzerBrowser S2 anti-phishing engine with online-updatable official-domain database, full-page translation, an on-device developer panel (F12, Eruda, remote debugging), Edge-style UI, complete Chinese/English localization, and GitHub-based update checks.

It does **not** bundle a forked Chromium build; the rendering engine is the system Chromium WebView, updated independently by the OS or Play Store. This keeps the APK around 6 MB and the engine current.

Licensed under the Apache License 2.0.
