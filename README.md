# LuminaRead

> **100% 零 WebView · 120Hz 原生 Android 小说与漫画阅读器**  
> Built with Kotlin, Jetpack Compose, custom Canvas pagination, and real AGSL Liquid Glass optics — 专为**平板（分屏 / 横屏双栏）**与**手机**打造的高颜值可 DIY 阅读器。

> [!NOTE]
> **免责声明 / Disclaimer**：LuminaRead 仅作为通用的本地文档/漫画阅读器与规则解析工具，**不内置、不托管、不推荐任何受版权保护的书籍、漫画或第三方书源网址**。用户自行导入的内容与书源需遵守当地法律法规及来源站点条款。

> [!TIP]
> **国内免 VPN 下载安装包**：在 [Releases 页面](https://github.com/MintSolstice/LuminaRead/releases/latest) 复制 APK 直链后，在最前面加上任一公益加速前缀即可直接下载（应用内「检查更新」已内置这 4 条国内优先线路）：
> `https://edgeone.gh-proxy.org/` · `https://gh-proxy.org/` · `https://hk.gh-proxy.org/` · `https://gh-proxy.com/`

---

## 关于作者 & 碎碎念

嗨！我是 **MintSolstice**，一个平时爱折腾 AI、更爱捧着平板狂炫小说的快乐大混子 🍹

做 LuminaRead 的初衷特别简单：市面上的阅读器不是不够好看，就是 DIY 空间太小，或者在我的平板上滑着不够丝滑（当然可能是我用的少了，可能我还没用到更好的）。本着「既然找不到完全戳中审美的那一款，不如拉上 AI 一起手搓一个」的心态，就有了这个小项目。

毕竟本人能力有限，全靠热爱和 AI 搭子硬肝，难免会藏着些奇奇怪怪的小 Bug。大家用着如果遇到翻车或者有好玩的点子，请多多担待，也欢迎提 Issue 拍砖/许愿，我会尽力修修补补～祝看书愉快！✨

---

## 核心亮点

### 1. 100% 零 WebView · 120Hz 原生阅读引擎
- 离屏 `StaticLayout` 原生排版引擎，彻底告别网页套壳卡顿，大书与长章节秒开。
- **横竖屏与分屏原子锚点同步**：旋转或调整分屏比例时零闪白、不丢阅读位置。
- **5 种丝滑翻页**：3D 中缝双栏仿真翻页（Curl）、覆盖（Cover）、平移（Slide）、淡入淡出（Fade）、无动画。
- **丰富美化 DIY**：4 种程序化纸感纹理（宣纸 / 棉纸 / 新闻纸 / 亚麻）、15 套精选日夜主题（默认霜白，含基础黑白组合）、16 款强调色及自定义 Hex 配色。
- **自由划词与批注**：跨行拖选水滴手柄、整句/整段快捷扩选、书签高亮、阅读统计与 16 周热力图，一键导出 Obsidian 友好 Markdown 笔记。

### 2. 真·AGSL 折射液态玻璃 UI
- Android 13+ 满血启用 `Backdrop` 光学管线（`vibrancy → blur → lens` 真实折射 + 菲涅尔高光亮边），低版本优雅降级 `Haze`。
- 全应用 Q 弹同心圆角滑块，导航栏与分段控制器随圆角档位丝滑联动。
- **清爽 5 大类设置**：`外观 / 阅读 / 听书 / 伴读 / 系统`，手机端一屏排开零横滑截断。
- **主题自适应轻提示胶囊**：替代易卡死黑底 `Snackbar`，新消息即刻顶替、确定性自动淡出（免疫无障碍服务超时延长）、首末页边界提示防刷屏冷却 + 轻震动、点击即消。

### 3. 全兼容 Legado 3.x 纯引擎书源 & 四步体检
- **零 WebView 纯 HTTP + Rhino 1.8.1 引擎**：支持真实域名级 `SourceCookieJar`（子域共享）、`jsLib` 自动预加载、`StrResponse`（`.body()`/`.headers()`/`.code()`）、`book`/`chapter`/`source`/`cookie`/`cache` 全局对象、`java.get(url, headers)`/`post`/`connect`/`ajaxAll`/`fetch`/`getElement`/`setContent`/纯 JDK AES 加解密/`toast`。
- **广泛兼容民间规则**：Legado 3.0 与异次元 / Legado 2.0 扁平漫画源、动态 `@js:`/`{{...}}` `searchUrl` 与 `exploreUrl`、单花括号 `{$.id}`、JSON-to-JS 结构化序列化（`JSON.parse(result)`）、安全单 `#` 正则替换（不误伤 `@css:#id`）、`preUpdateJs`/`formatJs`、自动清洗简介 `<br/>` 与 HTML 实体、每图独立 `,{headers}` / `@Header:{Referer:host}` 防盗链透传。
- **透明诊断与容错**：
  - 管理页新增**单源四步体检弹窗**（`搜索 → 详情 → 目录 → 正文/图片`），精准定位超时、JS 异常、规则过时或 `需WebView` 源。
  - 原规则抽出 0 章且响应 HTML 有效时，自动触发**同域名高密度章节集群智能兜底**并明确标记「智能兜底提取」。
  - 零断流多路国内镜像智能导入（`cdn.jsdmirror.com`、`gcore.jsdelivr.net`、`jsd.onmicrosoft.cn`、`gh-proxy` 等）、`yuedu://` / `legado://` 深链与导航页嗅探。
- **小说 / 漫画严格分舱**：独立的发现页、二级分类菜单（`FlowRow` 矩阵 + 按源浏览）、高速优先流式聚合搜书（`N源` 折叠）、阅读页一键换源与智能章节对齐。

### 4. 原生 120Hz 漫画阅读器
- 支持本地 `.cbz` / `.zip`（自然数字排序 + 按需单页解压防爆内存）、本地图片文件夹，以及 Legado `bookSourceType == 2` 在线漫画源（自动防盗链头注入与整话离线缓存）。
- **3 种阅读模式**：条漫（Webtoon 瀑布流）、日漫（RTL）、普漫（LTR）。
- 平板横屏**智能双页对开**（宽跨页图自动独占居中）、双指缩放（1x–4x）、双击放大、预加载与夜间压暗。

### 5. BYOK AI 伴读
- 支持 OpenAI 兼容 SSE 流式接口，内置 DeepSeek / 硅基流动 / 阿里百炼 / 火山方舟豆包 / Gemini / 自定义 Ollama 预设（自备 API Key）。
- **无打断现代交互**：平板右侧可自由拖宽分屏侧栏；手机三档弹簧抽屉（`36% / 50% / 84%`，下滑自动收起为双边磁吸悬浮气泡），拖拽期零正文重排闪白。
- 省 Token 分级上下文、本地零成本前文回忆、支持自定义伴读头像与昵称。

### 6. 三轨有声听书
- 免费微软 **Edge Neural** 高清神经音色（96kbps + 多角色有声剧场）、Android 系统/离线 TTS、外置 OpenAI/HTTP TTS 接口。
- 支持正文**点文选句跳读**、双 `MediaPlayer` 无缝切块、后台媒体通知，以及听书时自动将音量键归还媒体音量控制。

### 7. 多端云同步 & 应用内自动更新
- **百度网盘直连**（免 `SecretKey` OAuth2，仅读写专属目录 `/apps/LuminaRead/`）、标准 **WebDAV**（坚果云 / Alist / Nextcloud / 自定义）与单文件 `.zip` 本地备份/恢复。
- 7 项独立同步开关（书籍本体与 AI 聊天默认关闭；API Key 与云端密钥绝不上传）。
- 内置 **GitHub Releases** 零成本应用内检测更新（国内 4 路镜像优先免 VPN、安装包断点缓存复用、授权返回自动拉起安装）。

### 9. 多源无感自愈阅读 & 网址净化（v1.13）
- **多源无感自愈阅读**：单本书后台自动挂载最多 5 条备用源，正文质量体检发现残缺/防盗/乱码/断连时静默从备源对齐补全，主源断更时自动续接备源最新章节（零 WebView、零 AI 成本）。
- **我的书源订阅 & 发现体验升级**：自动记录订阅 URL 并支持增量同步（保留手动停用开关）；跨源同上榜自动加权展示 **`🔥 N源热推`**；发现榜单内置 30 分钟本地秒开缓存（Stale-While-Revalidate）。
- **零书源网页净化阅读 & 书架追更**：支持系统分享链接或手动粘贴网址直接纯原生 HTTP 净化开读（自动识别下一章），正文规则失效时自动走密度提取兜底；书架在线书支持一键刷新追更并显示 `+N` 新章角标。

### 10. Apple 级液态动效 & 设置信息架构进化（v1.14）
- **统一流体动效内核 & 镜面玻璃升级**：新增 `spatialSpring` / `detentSpring` / `LuminaAnimatedExpand` / `luminaSelectionPop`；全局分段滑块、底栏/侧栏导航、toast 灵动岛胶囊、滑动条拇指光晕均升级为 Apple 风格镜面高光与细腻阻尼动效；透明度全程严格走标准缓动（绝不喂弹簧）。
- **丝滑页面与抽屉转场**：打开/关闭书籍采用 Apple Books 景深缩放；阅读器目录与美化面板支持完整退出动画与内部标签方向滑动；在线书源 3 大标签页与设置 5 大分类均支持方向性平滑切换；修复书架角标与 `+N` 追更角标重叠。
- **Apple 风格设置信息架构整理**：新增分组小标题，`书架界面` 归入「外观」，`深色柔化插图` 归入「阅读」，`阅读字体` 与 `离线双词典` 收纳为默认折叠卡片，液态玻璃升级高对比几何折射预览卡，存储与缓存新增分段彩条可视化。
- **v1.14.1 细节打磨与 120Hz 性能优化**：手机书架顶栏收纳刷新追更至更多菜单并增加横向柔边渐隐（彻底告别「漫画」半字截断）；双栏中缝阴影严格限定仅在「仿真翻页」绘制（覆盖/平移/淡入/无动画纸面清爽无阴影）；背景光晕 `drawWithCache` 缓存渐变、聚光灯渐变缓存、全局滑块改 lambda `offset` 零重组、封面限 480×686 采样与消除已加载封面底层重绘。

### 8. 5 套风格迥异内置字体 & 免 VPN 离线双语词典
- 内置 5 套 SIL OFL 1.1 开源字体（随仓跟踪）：思源宋体、思源黑体、霞鹜文楷 Lite、寒蝉全圆体、霞鹜漫黑，另支持导入自定义 `.ttf` / `.otf`。
- 支持按需导入本地离线 SQLite 英汉词典（`ECDICT`）与汉语词典（`HanziDict`），断网/无 VPN 秒查。

---

## 从源码构建

### 环境要求
- **JDK 21**（配置 `JAVA_HOME`）
- **Android SDK**（`compileSdk = 37`、`minSdk = 26`、`targetSdk = 36`）

### 可选：启用百度网盘 OAuth2 登录
在仓库根目录（已被 `.gitignore` 忽略）创建 `local.properties` 并填入你的 AppKey：
```properties
BAIDU_APP_KEY=your_baidu_app_key_here
```

### 运行测试与构建
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

---

## 开源协议与致谢

本项目基于 [Apache License 2.0](LICENSE) 开源，第三方依赖与字体署名详见 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)。

再次感谢每一份宽容、建议和 Star，祝大家天天好心情、追书不断更！🎉
