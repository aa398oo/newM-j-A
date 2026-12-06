# HANDOFF：newM-j-A 会话交接

> **2026-12-06 10:25 状态速览（新会话从这里读）**
>
> - **文档已整理**：台账与本文件已从 `X:\handoff\` 移进仓库 `docs/`（跟着 git 走），新增 [INDEX.md](INDEX.md) 做导航；旧文档归档到 `docs/archive/`，豆包问答收进 `docs/豆包/`。
> - **「直通层」核心卖点片（D184，21:50 出片）**：换掉 Pillow 逐帧，改用 HyperFrames HTML composition（`teaser/passthrough/`：`index.html` + `styles.css` + `scenes.js` GSAP 时间线 + 本地 GSAP 3.15.0），26.000s / 1920×1080 / 30fps / 780 帧。分镜 A 开场「直通层」逐字升起 → B 12 个调用被 x=940 窄口压成橙碎片（GL4ES 红标）→ C 一束光切开 + 上下分离「所以我们绕开了它」→ D1 GL3.3/GLES3.2 双轨同步脉冲 → D2 六层 DEPTH 板 2D 阶梯堆叠（FBO 直接透传）→ D3 `#version 330 core` 划掉换 `320 es` + 六块地形拼合（multi-draw）→ E 手机升起 60 FPS / `Loading 58 mods` → F LOGO 扫光收尾。配乐 `teaser/make_audio5.py`（26s，机械 tick 加速 / 六层 bell / 六块 bass / 琶音）。成片 `teaser/passthrough.mp4` **1,149,039 字节**（crf28 + aac 64k，视频 280 kb/s），CRF16 母版 3.64MB 只留本机。三个硬坑：①`hyperframes render` 前置自检要 ffprobe（hard error），从 npm 取 `@ffprobe-installer/win32-x64@5.1.0` 并设 `HYPERFRAMES_FFPROBE_PATH`；②C 盘 <3GB 直接 `Low disk space` 退出；③深度层堆用 3D 透视会塌成一条斜板，必须纯 2D 阶梯。
> - **当前阶段**：M1 能玩原版 ✅；**M2 第一个验收项已通过**——2026-12-05 下午在原版 1.20.1 与 Fabric 1.20.1 两个实例上都真机进到了 Demo 世界（`shots/p3-launch.png` / `shots/p9-ingame.png` / `shots/f1-fabric.png` / `shots/f3-fabric-world.png`）。打通链路的三处修复：①Fabric 库只有 maven 坐标、没有 `downloads.artifact`，按坐标兜底 + 启动前 classpath 体检（D162）；②`libpojavexec.so` 的 0x1018c 被 D142 回退成 `blr x8`，原版与 Fabric 都因 `dlsym` 拿到 null 而 `pc=0` 崩溃，重新 patch 成 `mov x0,#0`（D169）；③FCL 的 classpath 漏了 `lwjgl-3.4.1-merged-modules.jar`，`org.lwjgl.glfw` 一个类都没有，建窗即 `NoClassDefFoundError: GLFWErrorCallbackI`（D170）。**M2 的「模组加载」也已验过**：Fabric API 0.92.13+1.20.1 放进 `mods/` 后真机进标题，日志 `Loading 58 mods:`（`shots/m3-fabricapi-title.png`）；Sodium 0.5.13 被 GL 3.3 检查在建 JVM 前拦下（`shots/m3-sodium-blocked.png`，D164/D172）。**直通层 P0 2026-12-05 15:00 真机跑通**：原版/Fabric 进世界（`shots/gl33-world-1.png`），Sodium 换 0.5.7（0.5.13 硬要 LWJGL 3.3.1）后也进世界（`shots/gl33-sodium-world.png`），补了 KHR_debug 导出、深度纹理格式、glMapBuffer、PROXY_TEXTURE_2D、lod-bias、shader 150/330→320 es、#error 引号、uvec3×vec3 共 9 处（D174/D177）；**Sodium 下 chunk 地形画不全也已修**（D178：直通层的 multi-draw 是空实现，且展开时把 `indices[i]==0` 当空指针——它其实是 ELEMENT_ARRAY_BUFFER 内偏移、0 是合法值，改循环展开后地形完整，`shots/s32.png`）；仍留 mipmap 的 `STBImageResize.nstbir_resize_uint8` 日志噪音（lwjgl 3.4.1 换 API）。诊断包补了三份启动现场（D163），GL4ES 下带 Sodium/Iris 启动会建 JVM 前被拦下（D164），Fabric 体检会读 loader 的 class 版本（D165），失败横幅自带「导出诊断包」按钮（D166），快照版缺 intermediary 时提示换正式版（D168）。**下载页 UI 已完成图片化改造**（D179，2026-12-05 下午）：模组/光影/材质/地图都改成带真实图标、作者、下载量、更新时间与分类的卡片，点卡片进详情页（大图标、四格统计、真实截图、按实例过滤的版本列表、一键安装）；地图用第一张截图当封面；版本列表加了自绘草方块/石头图标（正式版/快照）与 `2026/09/15 19:23` 日期；全局动效统一改用弹簧曲线（页面推入 `spring(0.6, 380)`、chip `spring(0.45, 700)`、卡片按下 0.96、个性化色点 24→28dp），并给详情页加了返回键处理。设计稿在 `build/mock/ui-list.png` / `build/mock/ui-detail.png`；代码编译通过（build37，APK 16:05:58）与三套静态自检。**下载页排版放松 + 顶部「下载」大字随滚动收起**（D180，16:40）：卡片与版本行间距放大、两个搜索框显式配色（默认未聚焦几乎与背景同色），列表上滑时标题与 chips 一起收起、回顶自动展开；第一版用 `firstVisibleItemScrollOffset` 换算在真机上误判——列表从「加载中」换结果时 offset≈119px，未滑就把头部收掉 70%，改成 `Modifier.nestedScroll` 累积滑动量后稳定为 0；build42 `BUILD SUCCESSFUL in 3m 59s`（build41 是 Gradle daemon 崩溃，不是代码错），**这一批还没装机验证**。**「超 · 先行预告 II」已出片**（D181）：24s / 1080p / 30fps，简洁·流畅·兼容·个性四个主题，全片不出现实机画面，产物 `teaser/teaser2.mp4`（1,826,873 字节）+ 渲染 `render_teaser2.py` + 音轨 `make_audio2.py`。**界面演示版预告已交付**（D182，2026-12-05 17:26）：`teaser/teaser3.mp4`（24s/1080p，12,599,231 字节）四段都用真机截图当主体（首页 / 下载页模组 / 版本卡矩阵 / 个性化页），借 clapper 的 device mockup 与 film grain+vignette、weapp-vite/promo-video 的章节编号；脚本 `render_teaser3.py` + `make_audio3.py` 可重渲染。**全代码界面动画版已交付**（D183，2026-12-05 20:15）：`teaser/teaser4.mp4`（27s / 1080p，1,283,898 字节）——界面不再用截图，首页 / 下载页 / 个性化页全部按 Compose 规格用 Pillow 逐帧绘制：tab 从「版本」滑到「模组」、列表上滚 400px 顶栏跟着收起再展开、切版本时 hero 内容闪一下、五个主题色整屏过渡；`render_teaser4.py`（单帧 0.27s、810 帧约 4 分钟）+ `make_audio4.py` 可重渲染；母版 `teaser4_hq.mp4`（3,281,069 字节）只留本机。素材仍是 16:15 的截图（状态栏带个人通知、个性化页是旧蓝色 UI），设备接回后重截再换。M3 未开始（FPS overlay 已做，基线没测）；M4 大部分完成；M5 Forge 后置到 beta 前（真机仍报 `Module org.lwjgl not found`）。
> - **「启动器交互演示」40s 出片（D185，2026-12-06 10:02）**：HyperFrames 工程 `teaser/launcher-walkthrough/`（index.html + styles.css + scenes.js + gsap.min.js + hyperframes.json + meta.json + package.json），全 UI 用 HTML/CSS 复刻（无截图），桌面点开 → 首页选原版 → 启动加载（进度条+日志）→ CSS 体素游戏 + 摇杆 → 下载页滚动 → 详情安装 → 个性化换蓝（`tl.to(':root', {'--accent':'#3b82f6'})` tween CSS 变量整站变色）→ 收尾 LOGO，40.000s / 1200 帧。配乐 `make_audio6.py`（audio6.wav 不入库）。成片 `teaser/walkthrough.mp4` **1,284,624 字节**（crf32 + aac48k）。验证靠 Pillow 像素统计（模型无图像输入）。**全部成片去仓库地址（D186，10:19）**：用户要求宣传片不含 github.com/aa398oo/newM-j-A，6 个渲染脚本删地址行、passthrough 全量重渲染、teaser1-4 共 2790 帧 Pillow 重画，6 支 mp4 全部重合成（teaser 802,419 / teaser2 801,816 / teaser3 1,355,910 / teaser4 1,278,083 / passthrough 1,145,983 / walkthrough 1,284,624 字节，均 <1.4MB push 线）。教训：后台 ps1 无 BOM 存盘被 GBK 误读，ffmpeg 路径含中文变乱码 → mux 静默失效（EXIT=0 假象），后台脚本中文路径必须 UTF-8 BOM 或纯 ASCII。
> - **「磁贴聚合」14s 产品短片（D187，2026-12-06 11:12）**：HyperFrames 工程 `teaser/magnetic-launch/`，一镜到底无硬切——空白虚空（噪点颗粒）→ 21 块 170×118 圆角磁贴从深处与边缘浮现、错峰漂浮 → 引力聚拢 back.out 吸附拼成启动器界面（呼吸浮动）→ 发光圆点三次轻点侧栏切三页（第二页背景 blur 下沉虚化）→ 11.5s 戛然而止 → Logo 冷青轮廓浮出 +「自研直通层」「游戏无比丝滑」定格，14.000s / 420 帧。配乐 `make_audio7.py`（14s，跟分镜：drone/错峰 bell/上滑/三声叮/静默/尾声）。成片 `teaser/magnetic.mp4` **954,115 字节**（crf28 + aac64k）。坑：全屏层 scale tween 会出顶部亮带（去掉 scale 只用 y+blur+opacity）；snapshot --at 不带 s 后缀。
> - **最近提交** `292a92d`（启动器交互演示 40s 成片 + 全部成片去掉仓库地址重渲染，D185/D186）。此前 `e5ba057`（「直通层」核心卖点片 26s：HyperFrames 工程 + 配乐 + 成片 1,149,039 字节，D184）。此前 `ba49e03`（先行预告 II 全代码界面动画版成片入库，1,283,898 字节；渲染/音频脚本与 D183 文档在 `0473252`）。此前 `0cef6ac`（界面演示版成片入库，1,454,924 字节；渲染/音频脚本与 D182 文档在 `02c784c`）。**注意**：成片因本机 GitHub 走 SteamTools 加速器，只有 ≤1.4MB 的 pack 能推上去，12.6MB 母版与 2.24MB 中间版只留本机（见 D182 代价）；此前 `8712aea`（下载页排版放松 + 顶部随滚动收起，D180；超·先行预告 II 成片入库，D181；**UI 改动待装机验证**）；此前 `3e02212`（下载页图片化 + 详情页 + 全局弹簧动效，D179）；此前 `ce0cd56`（Sodium 下地形完整：直通层 multi-draw 循环展开 + `indices[i]==0` 不再当空指针，D178）；此前 `4f16fc0`（直通层真机跑通：KHR_debug / 深度纹理 / glMapBuffer / PROXY_TEXTURE / shader 兼容改写，Sodium 0.5.7 能进世界，左半屏短按补点击，D174/D176/D177）；此前 `c256246`（游戏日志落盘：覆盖 log4j 配置到绝对路径 + `assets/indexes` 自愈 + 诊断包带 `latest.log`，D173）；此前 `683d9b4`（安卓版「超 · 先行预告」成片 18s/1080p + 渲染与音轨脚本，frames 不入库）；`e6d5230`（索引补预告片入口）；`66bac03`（libpojavexec 0x1018c 重新 patch 回 `mov x0,#0` + classpath 补 `lwjgl-3.4.1-merged-modules.jar`，原版与 Fabric 真机进世界，含 D169–D171）；`37bb730`/`88136e7`/`328a145`/`e7b2f31`（12-05 上午的 D163–D166）；`008ada1`（Fabric 库按 maven 坐标兜底 + classpath 体检，D162）。
> - **11-30 这轮做完的**：①测试后台（`scripts/test/run.mjs` 三件套+APK+真机冒烟；`server.mjs` 本地 Web 面板 7788，视觉重做成状态英雄区/检查卡/历史柱状图/真机卡/环境页脚）②入口可发现性（更多页改功能地图四组 + 按键/直通层说明对话框；首页与版本卡加齿轮）③功能路口（短码系统分享、直通层三处警告与说明、加载器注册表驱动、`docs/功能路口.md` 六类清单）。
> - **手机状态**：2026-12-06 10:25 仍被拿走（D179/D180 的 UI 改动与 D186 重渲染都还没装机验证）；此前 12:18 归还并连上 adb（HUPFIZ794HYD4X49），全天真机验证；**每次点首页版本卡前必须先 `uiautomator dump` 重新取 bounds**（卡片顺序随 `lastPlayedEpochMs` 变），截图预览 1960 宽 vs 实机 2712，按预览坐标点会点空。
> - **12-05 这轮做完的**：①定位并修掉 Fabric 启动失败（库无 `downloads.artifact` → classpath 缺 KnotClient，详见台账 D162）②加启动前 classpath 体检（KnotClient / intermediary / Mixin / ASM 四个关键 entry）③`-DFabricMcEmu=` 值 trim、plan 日志加 `fabric=` 计数 ④编译通过 + 三套静态自检全绿 ⑤提交 `008ada1` 并推送（手机不在，唯一能做的验证是静态自检）⑥诊断包补三份启动现场：`last-plan.txt` / `last-main-error.txt` / `last-fabric-check.txt`（台账 D163）⑦GL4ES 下启动带 Sodium/Iris 的实例时，建 JVM 前拦下并列出模组名、给两条出路（移除或切直通层），不再进去黑屏（台账 D164）⑧Fabric 体检加 class 版本检查：`KnotClient.class` 的 major > 61 就提示「loader 需要 Java N，请换 0.16.x」，不再让 JVM 抛 `UnsupportedClassVersionError`；顺带核对 M4 的「最后游玩时间」「首次启动引导」其实早已实现，纲领文档已同步（台账 D165）⑨失败横幅改成「文字 + 导出诊断包按钮」面板，失败当场就能分享现场（台账 D166）⑩真机复验发现 26.4-pre-2 + Fabric 0.20.1 的 profile 没有 intermediary（上游限制），体检提示改为「快照版没有映射表，换正式版再装」（台账 D168）⑪定位并修掉跨实例的 `pc=0` 崩溃：`libpojavexec.so` 0x1018c 的 `blr x8` 在 `dlsym` 拿到 null 时跳 0，原版也中招，重新 patch 成 `mov x0,#0`（台账 D169）⑫classpath 补 `lwjgl-3.4.1-merged-modules.jar`（`org.lwjgl.glfw` 只在 merged 里，core jar 一条没有），修掉 `NoClassDefFoundError: GLFWErrorCallbackI`（台账 D170）⑬**真机双双进世界**：原版 1.20.1 与 Fabric 1.20.1 都到标题并进入 Demo 世界（台账 D171，M2 第一个验收项通过）。⑭**模组真加载**：Fabric API 0.92.13 放进 `mods/` 后 `Loading 58 mods:`、标题左下 `Demo (Modded)`（台账 D172，M2 第二个验收项）；Sodium 0.5.13 被 GL 3.3 拦截横幅挡住、没建 JVM（D164 真机确认）。⑮**游戏日志终于落盘**：`-Duser.dir` 管不到 native `open(2)`，Android 进程 cwd 是 `/`，改成每次启动生成 `<gameDir>/log4j2-launcher.xml`（绝对路径）并用 `-Dlog4j.configurationFile` / `-Dlog4j2.configurationFile` 覆盖，`logs/latest.log` 从 0 到 150,806 字节；顺带补 `assets/indexes/<id>.json` 自愈（Fabric profile 是合并版、链只有一层，得靠 `jar` 字段找原版目录，三次才试对），诊断包再带一段 `latest.log` 尾部（台账 D173）。⑯**直通层 P0 真机首验**：KHR_debug 未导出 → 深度纹理格式 → glMapBuffer → PROXY_TEXTURE_2D/LOD_BIAS → shader ivec2 严格化 → assets 补 panorama，最终原版与 Fabric 在 gl33 下进世界（台账 D174）⑰**左半屏短按补点击**：标题屏按钮中心 1349 < 半屏 1356 被摇杆吞掉，`MovePad.isTapGesture()` + `GameHost` 记按下坐标 + `TouchInjector.tap()` 补发（台账 D176）⑱**Sodium 0.5.7 直通层进世界**：shader 330→320 es 通用版本改写、`#error "…"` 去引号、`_get_relative_chunk_coord(pos) * vec3(16.0)` 包 vec3；遗留 chunk 地形不全与 mipmap `NoSuchMethodError`（台账 D177；按键照搬 FCL 登记为 D175，用户已说不是当前主要任务）。⑲**Sodium 下 chunk 地形不显示的根因**：直通层的 `glMultiDrawElements*` 是空实现（只打 P2 日志不画），且 `glMultiDrawElementsBaseVertex` 展开时把 `indices[i]==0` 当空指针跳过——它其实是 ELEMENT_ARRAY_BUFFER 内的字节偏移，0 合法；改成循环展开后累计索引 2500 万、地形完整（台账 D178，`shots/s32.png`）。⑳**下载页图片化 + 详情页 + 全局弹性动效**：`ModrinthHit` 补齐 author/gallery/follows/date_modified 等字段，新增 `RemoteImage`（内存 LRU + `cacheDir/images` 磁盘缓存 + `inSampleSize` 采样 + 占位色淡入，零第三方依赖）、`ContentDetailScreen`（左 0.62 详情 / 右 0.38 版本列表）、自绘 `VersionGlyph` 方块图标，`RootScreen` 转场与各页卡片统一改弹簧曲线（台账 D179）。
> - **做完每个里程碑的固定动作**：编译 → 三个自检脚本（`check-sources` / `check-ui` / `check-touch`）→ 真机验证（能验则验）→ 提交 → 台账补 D 编号 → 更新 `项目纲领.md` 与本文。

## 一、会话备份

- **源**：`C:\Users\as150\.dsh\sessions\--C-Users-as150-Downloads-~9002~914D~9879~76EE--\session-e53d997e-f765-44bd-a648-9f25e7a1164b\session.v4.jsonl.zstd`（15,581,857 字节）
- **备份**：`X:\backup-会话-2026-11-28\session-e53d997e\session.v4.jsonl.zstd`
- **sha256（两者一致）**：`98DD74792F0F1B0DCF7E859FFAFA829D833B532439865D307208F8C344F076CA`

## 二、项目状态

- **仓库**：https://github.com/aa398oo/newM-j-A（PUBLIC，master 分支）
- **工作区**：`C:\Users\as150\Downloads\适配项目`（以 `X:` 挂载），工程家 `C:\Users\as150\Documents\deepseek-harness\newM-j-A`
- **最近提交** `40ea02d`「refactor(install): 加载器行改由注册表生成，加实现即出 UI」（2026-11-30 22:25；此前 `3192de3` 功能路口、`0ae57a2` 测试后台视觉、`0672e66` 测试后台 CLI、`43a99b6` Web 面板、`4e35340`/`ed8f84d`/`7fb947a` 直通层 P0、`3d907a6` 直通层定为主线）
- **目标**：`goal-54bfc1cb-bf24-4312-96a3-53f9903a2d90`，40 轮上限（本会话新建；旧会话的 `goal-1073e81d` 已不在此会话）

## 三、v2 大改版四条线进度

| 线 | 状态 |
|---|---|
| ① UX-21 局内按键 | 摇杆✅、轮盘 8 槽✅、角度滞回✅、收起球✅、点球展开✅、点中心收起✅、PLAY/EDIT 模式✅、4 秒自动收起✅、**编辑模式 UI✅（长按小球 1.5s → 点扇区循环换动作 → 点中心「完成」）**、**Prefs 持久化✅（`filesDir/action-pad.json` + SharedPreferences）**、位置归一化✅（`0919c8b`）；**未做**：小球拖动吸附边缘 |
| ② UI 重构 v2（UX-14~20） | **UX-14✅ 全站 sensorLandscape + 自绘 80dp 左侧 rail（启动/下载/设置/个性化/更多，3dp 蓝条选中）**、**UX-15✅ 蓝白色板（主蓝 #1E5EFF / 浅蓝底 / 卡片白 + 1dp 边框；补齐 M3 surfaceContainer 组，否则 Card 发紫）**、**UX-18✅ 个性化页（主题/主色/动效/HUD 四组 + 实时预览 + Prefs 持久化）**、更多页✅（版本管理/账号联机/诊断/关于）、版本页改子页面带返回；真机已验首页/下载/设置/个性化/更多五页（`5d49099`）；下载页真机反馈已修：`0a1639d` 去 TopAppBar / 头部压一行 / 搜索框 placeholder；`d2171ea` 整页单 LazyColumn，标题+搜索随滚动淡出，滚到中部版本区占满整屏（一屏 6 条）；**`4baf1b8` 下载页加「模组/光影/材质/地图」四个分类（Modrinth facets：地图=mod+worldgen，原版实例不过滤加载器、安装前拦截；模组/地图进 mods/、光影进 shaderpacks/、材质进 resourcepacks/；真机四 tab 均出结果并实装成功）**；**`8ece7f3` 点版本行进安装页（PCL 式安装预览：改版本名 + Fabric loader 选择 + 原版已装则跳过 + 生成 GameInstance；真机 26.4-pre-2 + Fabric 0.20.1 装成，生成 fabric-loader profile）**。**`cfa6e71` UX-16 首页三栏（封面 16:7 主色渐变 + 准备度三连 + 右栏版本画廊）**；**`76e0a1d` UX-17 内容列表分页（20 条/页，显式「加载更多」，按 project_id 去重）**；**`230f77b` UX-19 `.mptheme` 主题包（zip 内 theme.json，导入/导出走 SAF，自定义主色 + HUD 尺寸/透明度随包走）**；**`10f6f6c` UX-20 动效令牌（micro120/small180/medium260/large340 + Ease + PressSpring）**；四条线全部落地，**真机没验的是这些新页面在实机上的手感** |
| ③ Forge/NeoForge 兼容 | Forge 1.20.1 **能装**（`c7c5c96` 数据层 + `987d716` 进程内 JVM 执行器，安装页已接线，D117/D118）；**启动路径已接**（`2b295a8`，D119）：`MinecraftLauncher` 展开 `arguments.jvm` 的 16 条（`-p` module path / `--add-modules ALL-MODULE-PATH` / `--add-opens`）、替换三个占位符、patched jar 落到 `versions/<id>/<id>.jar`、安装期 JVM 也带这些参数（`ProcessorRunner.attach`）；**同一 JVM 可连跑 6 个 processor**（`594fac5`，D120：C++ 旧限制是「整进程一次 main」，改成按类名限流；每个 processor 落一份日志，失败时把尾部拼进报错）；**装完不用重启**（`649cba8`，D121：先建实例再起安装 JVM，gameDir/用户名/分辨率都是实例的；装失败回滚实例记录）；**已清场**：`ba2e879` 删除 ForgeInstaller/ForgeJvmRunner/JarModuleFixer（净减约 1600 行），保留 `LoaderInstaller` 接口做重写入口（D148），安装页 Forge 行显示「暂未支持（重写中）」 |
| ④ 术语「实例→版本」 | 已完成并提交（41 处） |

## 四、本轮新增/改动的文件

- `android\app\src\main\java\dev\mineport\launcher\input\MovePad.kt`（浮动摇杆逻辑，显式 MutableState）
- `android\app\src\main\java\dev\mineport\launcher\input\ActionPad.kt`（8 槽轮盘：ActionType/ActionSlot/PadMode/hit 滞回/markTouch/autoCollapseIfIdle）
- `android\app\src\main\java\dev\mineport\launcher\ui\game\MovePadOverlay.kt`（摇杆绘制）
- `android\app\src\main\java\dev\mineport\launcher\ui\game\ActionPadOverlay.kt`（收起小球绘制）
- 改 `game\GameHost.kt`（OWNER_MOVE_PAD 分流、actionPad 注入、收起/展开命中）
- 改 `game\GameActivity.kt`（MovePad/ActionPad 创建、padOverlay、空闲计时器）

## 五、豆包答复（重要，直接读）

`X:\豆包回复-v2大改版-2026-11-28.md`（52,454 字节，607 行）。三条结论：

1. **Forge**：「方案 C 的前提（1.17+ 不重映射）与事实不符；方案 A 能跑通但只适合做对拍基线；落地选『install_profile 驱动 + installer-core（Kotlin）+ 官方 FART/binarypatcher』的混合方案，**首发只做 1.20.1 + Forge 47.2.0**」。附录 A/B/C 有实测的 10 个 processor 参数、46 个安装期库、29 个运行时库，可照抄。
2. **UX-21**：`TouchButton` 要拆动作类型/模式/稳定 id/几何字段；编辑态**独占状态机 + 进入时 releaseAll**；轮盘命中用 **px + 径向带 + 角度滞回**（已照做）。
3. **Compose 横屏**：两个 Activity 都锁 `sensorLandscape` 并自接管 `configChanges`；GameActivity 另加 `resizeableActivity=false`、`hardwareAccelerated=false`；SurfaceView 不进 Compose 重组；断点用 `WindowSizeClass`、数值用 `LocalConfiguration`；API 36 / 折叠屏要准备竖屏降级。

豆包还要求补充 4 项材料（若要继续推 Forge）：`GameHostLayout`/`MovePad` 代码、`FabricLoaderInstaller` 产物结构、Pojav JRE 模块清单、targetSdk。

## 六、环境（复制粘贴用）

```powershell
cd X:\android
$env:TEMP = "X:\android\.toolchain\tmp"; $env:TMP = "X:\android\.toolchain\tmp"
$env:JAVA_HOME = "X:\android\.toolchain\jdk\jdk-17.0.21+9"
$env:GRADLE_USER_HOME = "X:\android\.toolchain\gradle-home"
& "X:\android\.toolchain\gradle-extract\gradle-8.9\bin\gradle.bat" -p X:\android compileDebugKotlin --console=plain
```

adb：`X:\android\.toolchain\sdk\platform-tools\adb.exe`（设备 HUPFIZ794HYD4X49，**2026-12-05 11:37 起断开**，用户暂时要用手机；上次实测：Xiaomi 2407FRK8EC / MT6989 / 1220x2712 / density 520 / font_scale 1.25 / Android 16）
git/gh：先把 `C:\Program Files\Git\cmd;C:\Program Files\GitHub CLI` 前置进 PATH。**这台机器的 `hosts` 把 github.com 等域名全指向 127.0.0.1（本机 SteamTools 代理，证书由自签根「SteamTools Certificate」签发，该根在系统受信任根里）**：git 的 schannel 在受限令牌下报 `SEC_E_NO_CREDENTIALS`，credential helper 走 sh 又会 `couldn't create signal pipe, Win32 error 5`。可行组合（2026-12-05 实测 push 成功）：
```powershell
$b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("x-access-token:" + (gh auth token).Trim()))
git -c http.sslBackend=openssl -c http.sslCAInfo=X:/android/build/merged-ca.pem `
    -c http.extraHeader="AUTHORIZATION: basic $b64" -c credential.helper= -c http.version=HTTP/1.1 push origin master
```
`merged-ca.pem` = Git 自带 `C:\Program Files\Git\ucrt64\etc\ssl\certs\ca-bundle.crt` + 导出的 SteamTools 根（`X:\android\build\` 下已有一份；build 在 .gitignore 里，不会进仓库）。token 用 `gh auth token` 现取，不要写进 config。

## 七、新会话接手建议

1. 先读 `docs/INDEX.md`（导航）与三份权威文档：`docs/项目纲领.md`（做什么/到哪了）、`docs/决策台账.md`（为什么 的 D 编号）、本文件（进度快照）；协作规矩见 `docs/AI-COLLAB.md`。旧 `UX-BACKLOG.md` 不在仓库里（UX-14~22 的设计已落进代码与台账）
2. `git log --oneline -15` 看最近做了哪些
3. 工作树干净；UX-21 收尾在 `0919c8b`（D99），UX-14/15/18 在 `5d49099`（D100/D101/D102），附属内容 `4baf1b8`（D103），安装页 `8ece7f3`（D104），动效令牌 `10f6f6c`（D105），顶栏压缩 `e247d4a`（D106），小球吸附 `63b14d9`（D107），首页三栏 `cfa6e71`（D108），内容分页 `76e0a1d`（D109），主题包 `230f77b`（D110），UX-22 T1–T6 在 `05cff16`/`ded0781`/`bb6b3ae`/`96473ac`/`d4583b7`/`5ec473a`（D111–D116），Forge 安装器 `c7c5c96`（D117）、Forge 执行器 + 安装页接线 `987d716`（D118）、Forge 启动路径 `2b295a8`（D119）、多 processor 连跑 + 诊断 `594fac5`（D120）、免重启 `649cba8`（D121）、首页封面立等距方块 `3887341`（D122）、main 限流改总次数 + FART exit 风险 `a0c1e01`（D123）、只看已装与卸载 `5059032`/`d985cec`（D124）、删版本可选清目录 `8aa42bb`（D125）、主题预设 `d040a38`、Forge 目录名对齐 `c7e2b3d`（D126）、版本已装标记 `48f93f3`（D127）、失败上屏 `7b6186f`（D128）
4. 下一步优先级：① **手机归还后先做真机回归**：Fabric 实例启动（先 `1.20.1 + Fabric 0.20.1`，比 26.4-pre-2 稳）→ 看是否停在 D165 的 Java 版本提示 → 直通层 P0 → Forge 进标题界面 → UX-22 六个动画 ② 手机不在时能做的只剩纯逻辑/文档：native 剖析器（M3 方案 1，要 NDK + 无真机验证，风险高）与 M4 细节；M3 基线测量必须真机 ③ 新加载器：Quilt 的 meta 服务 2026-12-05 复核仍不可达（`meta.quiltmc.net` fetch failed），源码已在 `install/QuiltLoaderInstaller.kt` 但**先别接**，避免装出跑不起来的加载器；NeoForge 与 Forge 一起后置
5. 真机已验证：rail 五项切换、个性化页主题/主色切换、更多页、下载页空状态。**待验**：编辑模式轮盘在游戏内表现（需要能进游戏）、个性化页深色模式、关闭动效开关后的页面切换
6. 截图流程（PowerShell 5.1 不支持 `-AsByteStream`）：`adb shell screencap -p /sdcard/ui.png` 再 `adb pull`；**点击坐标要用 `adb shell uiautomator dump` 取的 bounds**（截图预览 1960 宽 vs 实际 2712，按预览坐标点会点空）；静态自检三件套：`scripts/check-sources.mjs`（109 files / 34,864 lines）/ `check-ui.mjs`（306 项）/ `check-touch.mjs`（103 项）；Forge 逻辑另有 `python scripts/forge-verify.py`（PC 侧跑完 6 个 processor 并校验 SHA1）

## 2026-11-28 16:25 进度快照（用户要重启电脑开虚拟化，会话可能中断）

### 最近提交
- `43a2054` wip(forge): 补 libnet.so 替身绕过 boot layer 缺库崩溃（未验证）
- `e32d8f8` fix(forge): processor 走 IO 线程、异常展开 cause 链、--add-opens 粘成等号形式
- `2a6a70f` fix(jvm): 修好 JNI_CreateJavaVM -1，1.20.1 真正能启动

### 已完成并可复现
- 原版 1.20.1 在真机跑起来（Demo 模式）：JNI 建 JVM + GL4ES 渲染 + 触摸注入全通。关键修复是 `args.ignoreUnrecognized = JNI_TRUE`（版本 json 里混着 `-cp` 等启动器选项）。
- Forge 1.20.1-47.2.0 **安装全流程跑通**：6 个 processor（含 FART）全过，patched jar 4,791,112 字节、SHA1 与官方 PATCHED_SHA 一致，写出 `files/versions/forge-47.2.0/forge-47.2.0.json` + 同名 jar，实例 `gameDirName=instance-1824dfff`。
- 版本页 ▶ 按钮加了 `contentDescription = "启动 <名字>"`，可用 uiautomator 精确定位（列表按 lastPlayed 动态排序，固定坐标会点错实例）。

### 卡住的点：Forge 启动的 module layer
1. `--add-opens` 必须先粘成 `--opt=value`（HotSpot 只认等号形式），并且 target 改 `ALL-UNNAMED`——这一步**已生效**。
2. 传 `--module-path=` → JVM 初始化 boot layer 时解析 `java.naming` → `libnet.so` 不存在 → `UnsatisfiedLinkError` 进程 abort（日志在 `files/instances/<dir>/tmp/jvm-init.log`）。
3. 不传 module path → BootstrapLauncher 建 layer 找不到 `org.objectweb.asm`（nashorn 依赖）→ `FindException`。
4. `-Djdk.module.path=` 无效：`jvm-init.log` 明确写 “Ignoring system property options whose names match the '-Djdk.module.*'”。

### 当前方案（`43a2054`，编译中/未验证）
- 新增 `app/src/main/cpp/net_stub.c`（只有 `JNI_OnLoad`）+ CMake `add_library(net SHARED net_stub.c)`，`project()` 已改成 `CXX C`。
- `JvmLauncher.installNetStub()` 在 `start()` 里把 `nativeLibraryDir/libnet.so` 复制到 `<runtimeRoot>/lib/libnet.so`（已存在则跳过），然后恢复传 `--module-path=`。
- 验证方法：装机 → 版本页点「1.20.1 · Forge」那行的 ▶ → 若还报 `UnsatisfiedLinkError`，说明 libnio 需要真的 `NET_*` 符号，得从 Pojav 完整 JRE 里取 `libnet.so`（aarch64/bionic 版本）。

### 下一步（重启后按这个顺序）
1. `assembleDebug` 确认 APK 构建过；装机看 Forge 能否进标题界面。
2. 若 libnet stub 不够 → 找/编真正的 `libnet.so`，或改用 Pojav 的完整 runtime 包。
3. 修版本列表动态排序（点击漂移）：可改成稳定排序 + 点击时按 id 而非位置。
4. 按 `docs/真机回归-清单.md` 逐项验 UX-22 六动画、UX-21 局内轮盘、四分类安装。
5. `X:\android\docs\豆包求助-Forge启动-addopens.md` 已写好，可发给豆包检索 module layer 方案。

### 环境
- 编译：`cd X:\android; $env:TEMP=$env:TMP="X:\android\.toolchain\tmp"; $env:JAVA_HOME="X:\android\.toolchain\jdk\jdk-17.0.21+9"; $env:GRADLE_USER_HOME="X:\android\.toolchain\gradle-home"; & "X:\android\.toolchain\gradle-extract\gradle-8.9\bin\gradle.bat" -p X:\android assembleDebug --console=plain`
- 自检：`$node="C:\Users\as150\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe"; & $node scripts/check-sources.mjs; & $node scripts/check-ui.mjs; & $node scripts/check-touch.mjs`
- 注意：`Select-Object -First N` 截断 gradle 输出会让构建被 SIGPIPE 杀掉报 exit 1；判据用 `Get-Item app-debug.apk` 的 LastWriteTime。
### 16:30 补充（编译已通过、已推送）
- **重要发现**：`assets/runtime/lib/libnet.so` 是**真的**（99,256 字节），只是 `RuntimeStager` 解包时漏了它。所以不需要桩——`JvmLauncher.installNetStub` 已改成「优先 `context.assets.open("runtime/lib/libnet.so")` 解出真库，桩只作兜底」。
- 提交链已推送：`43a2054`（net_stub + CMake）→ `99e402d`（优先 assets 真库）。`git push` 成功 `e32d8f8..99e402d`。
- `assembleDebug` BUILD SUCCESSFUL（16:29:49），APK 里 `libner.so` 两份都在（assets 99,256 / jniLibs 桩 4,016）。
- **下一步验证只差一步**：装机 → 版本页点「1.20.1 · Forge」的 ▶。预期错误从 `UnsatisfiedLinkError: libnet.so` 消失，若变成 `FindException` 之外的东西就继续往下修；若 `--module-path=` 仍崩，说明还有别的 `lib/*.so` 缺（同样从 assets 补）。
## 2026-11-28 16:47 模拟器环境（用户重启后改在这里测试）

### X: 盘要重新映射
重启后 `subst X: C:\Users\as150\Downloads\适配项目` 会失效，所有 `X:\...` 路径都会报「找不到」。开工第一件事：
```powershell
subst X: "C:\Users\as150\Downloads\适配项目"
```

### adb 的 TEMP 问题
重启后 adb server 起不来：`cannot open C:\Users\as150\AppData\Local\Temp\adb.log: Permission denied`。把 TEMP 指到 X 盘并重建 server：
```powershell
$env:TEMP=$env:TMP="X:\android\.toolchain\tmp"; New-Item -ItemType Directory -Force -Path $env:TEMP
& "X:\android\.toolchain\sdk\platform-tools\adb.exe" kill-server; & "..." start-server
```

### 模拟器参数（emulator-5554）
- `ro.product.cpu.abi = x86_64`，但 `abilist = x86_64,arm64-v8a,x86` → **有 ARM 转译**，arm64-only 的 APK 能装（实测 `adb install` 成功，131,749,187 字节）。
- Android 15（SDK 35），竖屏 540x960，density 220，内存 3.9GB。app 强制 landscape → 实际 960x540。
- 小屏好处：安装页四行加载器全可见（真机 2712x1220 只显示到 Forge，OptiFine 被挤出）。
- 风险：libjvm.so 是 arm64 的，靠转译跑，性能和 JNI/GL 兼容性未知；Forge 安装的 6 个 processor 会更慢。

### 已在模拟器上验证
- 装 APK 成功、首页 rail + 空态正常、下载页清单能拉到（网络通）、搜「1201」命中 1.20.1、安装页正常、原版安装进度对话框正常（「下载 3600 个资源文件」+ 计数器）。
### 模拟器能力边界（17:05 实测）
- **UI 全通**：首页三栏、下载页五分类、安装页四行加载器全可见（960x540 反而比真机宽松）、设置/个性化（两栏 + 实时预览）/更多 三页都正常，主色默认蓝、命令方块随主色变。
- **游戏跑不了**：点「启动游戏」后 `:game` 进程 `F ATAL signal 6 (SIGABRT)`，栈在 `files/runtime/lib/server/libjvm.so (os::abort)`，前面是 `houdini`（Intel 的 ARM 转译层）日志。结论：**arm64 的 HotSpot 无法在 x86_64 模拟器的 houdini 转译下初始化**，这不是我们能修的。
- 分工：模拟器只做 UI/交互/动画验证；JVM、Forge 安装与启动必须回真机（arm64 原生）。
- 若要模拟器也能跑游戏，需要补一套 x86_64 的 JRE + LWJGL natives（Pojav 有 x86_64 分支），工程量大且首发目标是手机，暂不做。

## 2026-11-29 14:30 本轮突破：Forge 启动打通到 BootstrapLauncher

**结论**：Forge 1.20.1 在真机上已经能跑到 `cpw.mods.bootstraplauncher.BootstrapLauncher`
真正执行，模块系统全部通过（asm / lwjgl / FCL lwjgl 3.4.1 都被 JarModuleFinder 认出来了）。
当前卡在最后一个 JNI 符号：`UnsatisfiedLinkError: 'void java.net.InetAddress.init()'`。

**五个坑（细节见台账 D139）**
1. `--add-opens` 的 target 不能一律换 `ALL-UNNAMED`（调用方是具名模块 `cpw.mods.securejarhandler`）——保留原 target 再追加一条 ALL-UNNAMED。
2. JNI 建的 JVM **不认 `--module-path`**（`-Djdk.module.path` 也被 HotSpot 无视），只能让 BootstrapLauncher 的 `JarModuleFinder` 从 classpath 发现模块 → `-p` 的 jar 要进 classpath。
3. Android 的 `libnet.so` 缺 bionic 私有符号（`reuseport_available` 等）→ `app/src/main/cpp/net_stub.c` 用 `llvm-readelf --dyn-syms` 反查 `libnio.so` 补齐 12 个符号，`installNetStub` 总是用桩覆盖。
4. classpath 里重复 jar 会让模块重名 → 按 `absolutePath` 去重；`nashorn` 从 classpath 摘掉。
5. **最后一处**：`useFclLwjgl=true` 时生效的是 `files/runtime/lwjgl/lwjgl.jar`（3.4.1，FCL 打包），不是 `libraries/` 的 3.3.1；新建 `jvm/JarModuleFixer.kt`，在 `JvmLauncher.start()` 里对最终 classpath 的每个 jar 做「删 module-info + 写 Automatic-Module-Name」，跑通。

**提交**：`5fa2692`（net_stub 12 符号、JarModuleFixer、classpath 去重、plan 日志），已 push。

**下一步（很快）**
- 给 `net_stub.c` 补 `Java_java_net_InetAddress_init`（JDK 17 的 JNI 入口名，旧名 `initInetAddressIDs` 只覆盖 JDK 8），编译重测；再按报错逐个补。
- 之后进标题界面 → 提交 → 台账补 D140 → 收尾。

**其余进度（今天）**
- UX-22 动画从「独立命令方块」改成「长在图标上」，用户否掉叙事动画后收敛为「图标压缩 + 白闪」+ rail 拖拽惯性（D133）。
- 页面/状态切换过渡（`17a64b7`、D134）：分类 AnimatedContent、清单三态交叉淡入、安装页滑入、hero 交叉淡入、行按压。
- 性能第一批（`c9b5e32`）：`LIBGL_DEBUG` 仅调试时开、性能档位三档写 `options.txt`、按档选 GC、实例设置里可改。
- 按键层（`5fd60aa`/`961cb34`/`15a122b`、D136–D138）：全屏 overlay、屏幕千分比定位、8 个圆按钮、尺寸手柄、选中后再点改键、长按中心重置。

## 2026-11-29 16:10 本轮突破（Forge 启动链）

- **已跨过**：JVM 创建、libnet（真库 + libnetcompat 分工）、`--add-opens` 双 target、module path、ASM 模块名、LWJGL 合并成单一 `org.lwjgl` 模块。
- **当前卡点**：`ServiceConfigurationError: ImmediateWindowProvider ... NoClassDefFoundError: org/lwjgl/glfw/GLFWImage`。`lwjgl.jar` 合并后确有该类（1118 entry），但 Forge early display 的类加载器看不见它。
- **下一步**：反编译 `BootstrapLauncher` 确认 early display 用的是哪个 `ModuleLayer`，再决定是把 `org.lwjgl` 显式塞进那个层，还是把 glfw 类补进 `fml_earlydisplay`。
- **原版 1.20.1 已能稳定进标题界面**（Demo），说明渲染与 JVM 链路本身没问题，卡点只在 Forge 的模块层。
- 提交：`84aff08`（libnet 分工、asm 模块名、lwjgl 合并、AMN 补齐）；台账 D140。


## 2026-11-29 17:20 本轮进展（Forge 生态 + 实例管理）

### 已完成
- **原版 1.20.1 在真机上能进标题界面、能进 Demo 世界**（截图 v16-title.png / 之前的世界截图），JVM 启动链稳定。
- **Forge 启动链推进了 5 个坑**（都在 `JarModuleFixer` / `JvmLauncher` / `net_compat`）：
  1. libnet 分工：真 libnet.so 提供 63 个 `Java_java_net_*`，另编 `libnetcompat.so` 补 11 个 bionic helper，`RTLD_GLOBAL` 预载（豆包纠正后重做）。
  2. `--add-opens` 保留原 target 并追加 ALL-UNNAMED（具名模块 `cpw.mods.securejarhandler` 需要原 target）。
  3. `--add-modules`/`--add-exports` 粘成 `--opt=value`（JNI 下唯一有效写法）。
  4. asm 模块名按官方：`asm-analysis` → `org.objectweb.asm.tree.analysis`（不是 `.analysis`）。
  5. lwjgl 拆分合并：`lwjgl.jar`(system) + `merged-modules`(glfw/opengl/sdl) 合成一个 1607 entry 的 jar，写 `Automatic-Module-Name: org.lwjgl`；natives jar 跳过模块化。
- **实例管理修复**：删掉未安装的 1.21.0 实例、把原版 1.20.1 改名「原版 1.20.1」，版本页 now 三行（Forge / 原版 / Fabric），`启动 原版 1.20.1` 可定位。

### 仍卡住
- Forge 走到 `BootstrapLauncher` 真正执行，但 `fml.earlydisplay.DisplayWindow` 加载 `org.lwjgl.glfw.GLFWImage` 时 `NoClassDefFoundError`。
- 已确认：类的确在合并后的 lwjgl.jar 里（1607 entry、116 个 glfw 类）、模块名 `org.lwjgl` 正确、`JarModuleFinder` 能看到。
- 推测：`BootstrapLauncher.defineModules(configuration, List.of(boot), clf)` 的 parent 只有 boot layer，early display 的 `ModuleClassLoader` 看不到 classpath 里的 unnamed 模块；而 `org.lwjgl` 又没被 `requires` 拉进 configuration。
- **死路记录**：`--module-path=` 在 `JNI_CreateJavaVM` 下被忽略（`-Djdk.module.path` 也被 HotSpot 明确无视），所以不能靠它把 lwjgl 塞进 boot layer；把 lwjgl 从 classpath 剔除后立刻 `NoClassDefFoundError: org/lwjgl/system/Struct`，证明 module path 根本没生效。
- 下一步（若继续）：打印 BootstrapLauncher 的 `jarFinder` 输出 / 给 early display 的 jar 打补丁改 `requires` / 或把 lwjgl 类复制进 `fmlearlydisplay` 的 jar。都属于「改 Forge jar」级别，成本高。

### 未完成
- **基线帧率还没测到**：`dumpsys SurfaceFlinger --latency "<layer>"` 的层名带 `(` `)`，PowerShell 传参被 sh 解析失败；`input keyevent 131`(F3) 不进 MC 的 GLFW 输入。下一轮改用 Python 调 adb 或 `screenrecord` 数帧。
- 路线 C（GL 3.3→GLES 3.2 直通层）还没开始搭骨架。

## 2026-11-29 18:10 本轮进展（Forge 推进到渲染线程）

**已解决**
- **early display 绕过**：`JvmLauncher.ensureFmlConfig()` 在 Forge 启动前把 `config/fml.toml` 的 `earlyWindowControl` 纠正为 `false`（首次启动会被 Forge 写成 true，所以是「纠正」不是「追加」）。真机验证 `ServiceConfigurationError`/`GLFWImage` 彻底消失。
- **profile 库补齐**：`install_profile.json` 的 46 个库里 6 个不在 `version.json` 的 29 个里（fmlcore、javafmllanguage、lowcodelanguage、mclanguage、forge universal、mcp_config）。设备上那次安装漏下 → 启动报 `Invalid paths argument, contained no existing paths`。已逐个补下（PC 下载 → `/data/local/tmp` → `chmod 644` → `run-as cp`）。
- **nashorn 恢复**：ASM 转自动模块后 requires 能满足，把 nashorn-core 加回 classpath（Forge 启动脚本要 `NashornScriptEngineFactory`）。

**当前卡点**
- `Fatal signal 11 (SIGSEGV)` 在 **Render thread**，`pc = 0`（空函数指针），backtrace `#01 libpojavexec.so+0x1018c` → 反汇编是 bytehook 的 `hookExec` 里 `blr x8`，GOT 槽为 null。原版不崩，差异在 Forge 的 GLFW 初始化路径。
- 下一步：要么在 `libpojavexec` 侧补 hook 目标，要么让 Forge 走 MC 自带 GLFW 的 Java 类 + FCL 的 native 桥（需要 `-Dorg.lwjgl.glfw.libname=` 之类）。

**已落地但未接线**
- 路线 C 骨架：`app/src/main/cpp/ng_gl_passthrough.cpp`（约 480 行，导出 70 个 GL 3.3 入口 + `probeOnce()` + `mineport_gl_backend()`），CMake 目标 `gl33passthrough`，APK 里 55,288 字节。接线用 `-Dorg.lwjgl.opengl.libname=libgl33_passthrough.so`。

**验证命令备忘**
- 装库到 app 私有目录：`adb shell chmod 644 /data/local/tmp/x.jar` → `adb shell run-as <pkg> cp /data/local/tmp/x.jar /data/user/0/<pkg>/files/...`（`sh -c "cat > ..."` 会 Permission denied）。
- 抓崩溃：`adb logcat -d -s libc:F DEBUG:V`，搜 `Fatal signal` 与 `backtrace`。

## 2026-11-29 18:50 本轮进展（Forge 攻坚）

已提交 `aa28836`（`458f8ab..aa28836` 已 push），台账 D142。

### 修好的
1. **libpojavexec 空指针**：`forkAndExec` hook 用 dlsym 拿原函数指针，JDK 17 的 `ProcessImpl.forkAndExec` 是 registerNatives 注册的、没有导出符号 → 跳 0 崩溃。patch `libpojavexec.so` 偏移 0x1018c `blr x8` → `mov x0,#0`，patch 后的 so 已入库（`.gitignore` 例外）。
2. **early display**：`ensureFmlConfig` 把 `config/fml.toml` 的 `earlyWindowControl` 强制改 false → `ImmediateWindowHandler` 走 DummyProvider，`ServiceConfigurationError` / `GLFWImage` 消失。
3. **profile 库**：设备上补了 fmlcore / javafmllanguage / lowcodelanguage / mclanguage / forge-universal 五个 jar。
4. **nashorn**：删掉 classpath 的 nashorn 过滤（Forge 启动脚本要用 `NashornScriptEngineFactory`）。

### 还卡着
`NoClassDefFoundError: org/lwjgl/glfw/GLFWErrorCallbackI`。类在 `lwjgl.jar`（1607 entries）里，但 `BootstrapLauncher` 的 `ModuleClassLoader` 只在 module layer 的 configuration 里找包，`org.lwjgl` 没被 roots requires → 不进 layer。注入 116 个 glfw 类 + 359 个 system 类到 `fmlloader` jar **无效**（错误不变），说明发起加载的不是 fmlloader。

### 结论 / 建议
Forge 最后一关是 `BootstrapLauncher` 的模块层可见性，要么改它的 layer 构建（把 org.lwjgl 加进 roots，等于 fork 一份 Forge 引导器），要么接受这个成本。**建议 Fabric 线先发版**（原版 + Fabric 都能进游戏），Forge 作为后续专项。


### 决策：Forge 后置（2026-11-29）

按用户决定，Forge 攻坚**后置到 beta 版前**做专项。当前主线回到原版 + Fabric 的可用性与性能：路线 C（GL 3.3→GLES 3.2 直通层）接线 + 帧率测量。

### 2026-11-29 19:10 追加
- 提交 `dfc2f05`：编辑态拖动吸附参考线（中线/贴边/相邻键，10dp 内吸，绿色全屏细线）+ `RenderBackend.GL33`「GL 3.3 直通（实验）」后端选项（切 `-Dorg.lwjgl.opengl.libname=libgl33passthrough.so`）。
- check-touch 99/99、check-ui 300/300、check-sources 78 files / 17547 lines。
- Forge 按决定后置到 beta 前专项；主线回原版 + Fabric 的可用性与性能。

## 2026-11-29 21:00 离线收口（手机不在，M2 前置全部做完）

用户手机拿去用一周，这一轮把**不依赖真机**的活干完了。最近提交 `1955814`。

### 做完的（七个提交）

| 提交 | 内容 |
|---|---|
| `4edf943` | `docs/项目纲领.md`：五里程碑（M1 原版✅ / M2 Fabric+模组⬜ / M3 性能⬜ / M4 体验🟡 / M5 Forge⬜）+ 不做清单 |
| `bbf0130` | 流畅档自动降分辨率 0.75（像素 -44%，纯调度层） |
| `1c3874b` | 启动前实例自检：缺 json/jar/assets 时卡片挂红点，点开逐项说明 |
| `bf322e4` | 装 Sodium/Iris 这类要 GL 3.3 的模组前，先弹窗讲清代价（不拦死） |
| `7dba80b` | 首次启动引导：三步卡 + 「下载一个版本」「导入现有版本」 |
| `b1219b2` | 屏幕右上角 FPS：符号拦截 `eglSwapBuffers`，每秒刷新（M3 前置） |
| `1955814` | 体检按 `fabric.mod.json` 查 GL 3.3 依赖，用户自己拖进 mods/ 的也认得出 |

### 真机回来第一件事（M2 验收）

1. 装最新 APK，启动 Fabric 26.4-pre-2（**先 force-stop**，一个进程只能建一次 JVM）
2. 进标题后点「Mods」确认 Fabric 加载器工作
3. 下载页装 Sodium：会先弹 GL 3.3 警告 → 点「仍然安装」
4. 点启动，看右上角 FPS 小字（应该出现具体数字，说明拦截生效）
5. **关键判断**：进世界还是黑屏/崩溃。这是 M2 的核心未知数

### 仍然卡着的

- **Forge**：`BootstrapLauncher` 的 ModuleLayer 看不见 classpath 的 `org.lwjgl`。已排除：`--module-path=`、`-Djdk.module.path`、`-Dfml.earlyprogresswindow`、把类注入 fmlloader/fmlearlydisplay、关 FCL lwjgl。**只剩一条没试**：把 `org.lwjgl` 注册成 `BootstrapLauncher` 的 root modules（要改它的启动参数，见 D142）。
- **帧率数字本身**：FPS overlay 已就位，但**还没在真机上看到过任何数字**；GL4ES 的实际帧率仍是未知。

### 自检

`check-sources` 80 files / 18093 lines / 0 unbalanced；`check-ui` **328/328**；`check-touch` **103/103**。


## 2026-11-29 21:45 Forge 清场（`ba2e879`，D148）

- 删除 3 个 Forge 实现文件（ForgeInstaller 488 行 / ForgeJvmRunner 127 行 / JarModuleFixer 246 行）+ `JvmLauncher`/`MinecraftLauncher`/`VersionInstallScreen`/`GameActivity` 四处引用分支，净减约 1600 行。
- 保留 `install/LoaderInstaller.kt`：`interface LoaderInstaller` + `LoaderInstallers` 注册表，现在只有 `FabricInstaller`；KDoc 写了重写的三步流程（新建实现 → `all` 加一行 → UI 自动变「点击选择」）和两条踩坑经验（`JarModuleFinder` 读不出带 `module-info.class` 的 jar、`config/fml.toml` 的 `earlyWindowControl = false`）。
- `libpojavexec.so` 的 `0x1018c` 从 `mov x0, #0` 改回 `blr x8`——patch 是为 Forge 的 `forkAndExec` 崩溃，原版不需要。
- 验证：`compileDebugKotlin` 1m45s / `assembleDebug` 28s 成功；check-ui **298/298**、check-touch **103/103**、check-sources 78 files / 17145 lines。
- 下一轮：手机回来后验 M2（Fabric 启动 + 装 Sodium 能否进游戏），这是「能玩模组」的关键未知数。
