# SwiftFox 浏览器

**轻快 · 安全 · 为移动而生** — 一款为 Android 9+ 打造、**APK 内置 Gecko 内核**的浏览器。

SwiftFox 把 Mozilla GeckoView（Gecko 162 / Firefox 内核）直接打进 APK，渲染、JavaScript、网络与存储全部由内置 `libxul` 提供，**不依赖系统 WebView**，也不受设备厂商内核版本影响。应用层实现了完整浏览器产品能力：多标签、下载、密码簿、安全引擎、翻译、开发者面板、主题与国际化。

[English summary](#english)

---

## 1.1.0 更新

- **全新极简图标**：几何狐狸，去掉速度线与细节，48dp 下依旧清晰；同步更新通知栏图标与新标签页 Logo。
- **内置 GeckoView 162 内核**：APK 自带 libxul，脱离系统 WebView；设置内「Gecko 内核」显示真实内核版本。
- **全功能迁移到 Gecko**：多标签冻结、下载、整页翻译、密码簿、S2 安全引擎、页内查找、全屏视频、文件选择、摄像头 / 麦克风 / 定位权限、JS 弹窗、HTTP 认证。
- **内置 WebExtension 桥**：`sfbridge` 扩展通过 `sendNativeMessage` 双向通信，为页面提供控制台采集、登录表单识别/填充、整页翻译、Blob 下载等能力。
- **翻译增强**：Bing 翻译（自动识别源语言）优先，Google 与 MyMemory 兜底；本地缓存带版本号，避免脏数据。
- **下载增强**：Gecko 外部响应（需登录态 / 一次性签名的地址）由内核流直接落盘，进度与通知实时更新。

---

## 功能

### 浏览体验
- **内置 Gecko 内核**：GeckoView 162.0，随 APK 分发；「设置 → 关于 → Gecko 内核」可查看版本。
- **多标签**：底部标签按钮显示数量，标签管理页以卡片网格展示真实网页；切换时后台标签冻结（`session.setActive(false)`），保持低内存占用。
- **新标签页**：仅 Logo、品牌名与搜索框的极简首页，自带深浅色适配。
- **Edge 风格 UI**：顶部地址胶囊 + 返回 / 前进 / 主页 / 标签 / 菜单底栏，全部原生控件。
- **桌面版网站**：切换 Gecko UA / viewport 模式并重新加载。
- **页面缩放**、**页内查找**（原生 Finder + 上一个 / 下一个）、**分享**、**书签**、**历史记录**。
- **深色模式**：三态主题 + Gecko `preferredColorScheme` 让网页跟随深色。
- **旧网站兼容模式**：关闭严格跟踪保护、放宽混合内容与 insecure 连接策略。
- **全屏视频**：`ContentDelegate.onFullScreen` 隐藏系统栏与浏览器 chrome。
- **文件上传 / 摄像头 / 麦克风 / 定位**：Gecko `PromptDelegate` / `PermissionDelegate` 完整桥接。

### 下载
- Gecko 外部响应自动接管；普通直链仍走**多线程分段下载**（1–8 线程可调）。
- **断点续传**：分段进度写入 `.sfmeta`，暂停 / 进程被杀后可继续；内核流式下载支持取消与进度。
- 通知栏显示文件名、百分比、速度，支持暂停 / 继续 / 取消。
- **GitHub / raw.githubusercontent.com 加速**：自动尝试 `ghfast.top`、`ghproxy.net`、`gh-proxy.com` 并回退直连。
- 保存到 `Download/SwiftFox`，也可通过 SAF 选择任意文件夹。
- 完成后可直接预览：图片（手势缩放）、视频 / 音频（进度条）、APK / PDF / 压缩包交给系统。

### 密码簿
- 自动识别登录表单（内置内容脚本），提交后弹出保存提示，用户名与密码可编辑，密码支持眼睛显隐。
- 再次访问同站时提示「填充并登录」，填充后自动提交。
- 存储为 SwiftFox 自有 **`.ozer`**：GZIP → AES-256-GCM，密钥由 **Android Keystore** 硬件保护且不可导出，AAD 绑定包名与 ANDROID_ID。

### OzerBrowser S2 安全引擎
- 内置 100+ 品牌官网库，支持从仓库 `security/official_sites.json` 在线更新。
- 本地检测：品牌词伪装、拼写克隆、同形异义、官方域名前缀伪装、可疑顶级域、Punycode、IP 直连、钓鱼关键词；页面内容二次确认降低误报。
- 命中后底部面板提示「您访问的网站可能伪造」，提供「前往官方网站」与「仍然继续访问」。

### 网页翻译
- 简繁中文、英、日、韩、法、德、西、俄、阿整页翻译，保留结构与样式。
- Bing（自动识别）→ Google → MyMemory 三级后端，分批并发 + 内存/磁盘缓存，一键恢复原文。

### 开发者面板
- **F12**（或 `Ctrl+I` / `Ctrl+J`）打开，也可从菜单进入。
- 展示 URL、标题、User-Agent、实时 Console、网络面板、JavaScript 执行器（经内置扩展在页面上下文执行）。
- **完整 DevTools**：一键注入 [Eruda](https://github.com/liriliri/eruda)（MIT）。
- 支持桌面 Chrome `chrome://inspect` 远程调试。

### 国际化与设置
- 全局中英文切换，所有文案、新标签页、安全警示均随语言变化。
- 搜索引擎：Bing（默认）、Google、百度、搜狗、DuckDuckGo、自定义模板。
- 下载目录 / 线程数 / 加速 / 通知、翻译目标语言、清除浏览数据、恢复默认设置。
- GitHub 更新检测：读取 Releases API，展示亮点，多线程 + 镜像加速下载 APK 并调起安装。

---

## 架构说明

| 需求 | 实现方式 |
| --- | --- |
| 真正的内置内核 | `org.mozilla.geckoview:geckoview:162.0.20261204170453`，APK 内打包 `libxul.so` 等二进制，不依赖系统 WebView，内核版本固定可查。 |
| 页面 JS 能力 | GeckoView 不提供 `evaluateJavascript`，因此内置 WebExtension（`assets/extensions/sfbridge`）通过 `sendNativeMessage` 与 App 长轮询通信；内容脚本负责 console、表单、翻译与 Blob 下载。 |
| GPU / 渲染 | 由 Gecko 的 WebRender / 硬件合成负责；应用侧开启 `hardwareAccelerated`，不强行指定 Vulkan。 |
| 内存 / 启动 | 标签冻结、`largeHeap=false`、延迟初始化、字体图标无位图资源。 |
| 旧内核兜底 | 内置内核即固定版本，配合「旧网站兼容模式」放宽策略，避免双内核带来的体积与维护成本。 |
| F12 面板 | 原生面板（Console / JS 执行 / 页面信息）+ Eruda 页内 DevTools + 远程调试三件套。 |
| 翻译引擎 | 在线接口 + 本地缓存，不内置离线模型。 |

---

## 构建

环境：JDK 17、Android SDK **37**、Gradle **9.3.1**、AGP 9.1.0。

```bash
# 生成签名（仓库中不包含密钥）
keytool -genkeypair -v -keystore app/swiftfox-release.jks \
  -storepass 123456 -keypass 123456 -alias swiftfox \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SwiftFox"

# 构建（release 包含 arm64-v8a + armeabi-v7a）
gradle :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

调试包仅包含 `x86_64`（便于模拟器联调）：`gradle :app:assembleDebug`。

`local.properties` 中的 `sdk.dir` 需指向本机 Android SDK。

---

## 隐私

- 浏览记录、书签、密码、下载记录全部保存在本机。
- 安全引擎检测完全本地执行，不上传 URL 或页面内容。
- 翻译仅将待翻译文本发送至翻译服务。
- 不含统计与广告 SDK。

---

## 第三方组件

详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与应用内「设置 → 关于 → 开源许可」。

- GeckoView / Gecko — MPL-2.0
- AndroidX / Material Components — Apache-2.0
- Kotlin / kotlinx.coroutines — Apache-2.0
- Material Icons — Apache-2.0
- Eruda — MIT

---

## 许可

SwiftFox 源代码以 [Apache License 2.0](LICENSE) 发布。

Android 是 Google LLC 的商标；GeckoView 与 Firefox 是 Mozilla Foundation 的商标。本项目与 Google、Mozilla 均无关联。

---

## English

SwiftFox is a lightweight Android browser that **bundles the GeckoView 162 engine (Mozilla Gecko) inside the APK**, so rendering, JavaScript, networking and storage do not depend on the system WebView. It ships multi-tab browsing with frozen background tabs, a multi-threaded resumable downloader with GitHub mirror acceleration plus engine-stream downloads, an AES-256-GCM + Android Keystore password vault (`.ozer`), the local OzerBrowser S2 anti-phishing engine with an updatable official-domain database, full-page translation (Bing → Google → MyMemory fallbacks), an on-device developer panel (F12, Eruda, remote debugging) backed by a built-in WebExtension bridge, Edge-style UI, full Chinese/English localization, and GitHub update checks.

Licensed under the Apache License 2.0.
