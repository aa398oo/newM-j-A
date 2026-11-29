#!/usr/bin/env node
/**
 * 界面骨架静态自检（UX-14 全站横屏 + 左侧 rail、UX-15 配色、UX-18 个性化）。
 *
 * 无手机时用它对「导航结构 / 配色定案 / 偏好存储」这些容易被后续改动悄悄改回去的
 * 契约做断言。触控链路另有 scripts/check-touch.mjs。
 *
 * 用法：node scripts/check-ui.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (rel) => {
  try {
    return readFileSync(join(root, rel), 'utf8');
  } catch {
    return null;
  }
};

// 只留代码行（剥掉整行注释），避免把「历史做法」的注释当成实现命中。
const codeOnly = (src) => (src ?? '').split('\n').filter((l) => !l.trim().startsWith('//')).join('\n');

const checks = [];
const add = (name, ok, detail = '') => checks.push({ name, ok, detail });
const must = (name, src, pattern, why) =>
  add(name, src !== null && pattern.test(codeOnly(src)), src === null ? '文件缺失' : why);
const mustNot = (name, src, pattern, why) =>
  
add(name, src !== null && !pattern.test(codeOnly(src)), src === null ? '文件缺失' : why);

const manifest = read('app/src/main/AndroidManifest.xml');
const perfProfile = read('app/src/main/java/dev/mineport/launcher/performance/PerformanceProfile.kt');
const gameInstance = read('app/src/main/java/dev/mineport/launcher/data/GameInstance.kt');
const rootScreen = read('app/src/main/java/dev/mineport/launcher/ui/RootScreen.kt');
const theme = read('app/src/main/java/dev/mineport/launcher/ui/theme/Theme.kt');
const prefs = read('app/src/main/java/dev/mineport/launcher/ui/prefs/Prefs.kt');
const personalize = read('app/src/main/java/dev/mineport/launcher/ui/personalize/PersonalizeScreen.kt');
const more = read('app/src/main/java/dev/mineport/launcher/ui/more/MoreScreen.kt');
const motion = read('app/src/main/java/dev/mineport/launcher/ui/motion/Motion.kt');
const glyph = read('app/src/main/java/dev/mineport/launcher/ui/motion/RailGlyph.kt');
const main = read('app/src/main/java/dev/mineport/launcher/MainActivity.kt');
const app = read('app/src/main/java/dev/mineport/launcher/MineportApplication.kt');
const instances = read('app/src/main/java/dev/mineport/launcher/ui/instances/InstancesScreen.kt');
const instanceStore = read('app/src/main/java/dev/mineport/launcher/data/InstanceStore.kt');
const downloads = read('app/src/main/java/dev/mineport/launcher/ui/downloads/DownloadsScreen.kt');
const contentTab = read('app/src/main/java/dev/mineport/launcher/ui/downloads/ContentTab.kt');
const contentInstaller = read('app/src/main/java/dev/mineport/launcher/mod/ContentInstaller.kt');
const modrinth = read('app/src/main/java/dev/mineport/launcher/mod/Modrinth.kt');
const padPrefs = read('app/src/main/java/dev/mineport/launcher/input/PadPrefs.kt');
const gameActivity = read('app/src/main/java/dev/mineport/launcher/game/GameActivity.kt');

// —— UX-14 全站横屏 ——
must('UX-14 MainActivity 横屏', manifest, /MainActivity[\s\S]{0,400}?screenOrientation="sensorLandscape"/,
  'MainActivity 的 screenOrientation 应为 sensorLandscape');
mustNot('UX-14 不再锁竖屏', manifest, /screenOrientation="portrait"/,
  'manifest 里不应再有 portrait（GameActivity 是 sensorLandscape）');
must('UX-14 旋转不重建', manifest, /MainActivity[\s\S]{0,400}?smallestScreenSize/,
  'MainActivity 的 configChanges 要含 smallestScreenSize');
must('UX-14 rail 宽 80dp', rootScreen, /\.width\(80\.dp\)/, '左侧导航 rail 宽度应为 80dp');
must('UX-14 选中态 3dp 蓝条', rootScreen, /\.width\(3\.dp\)[\s\S]{0,160}?background\(cs\.primary/,
  '选中项左侧贴边 3dp 主蓝条');
must('UX-14 rail 底部版本号', rootScreen, /BuildConfig\.VERSION_NAME[\s\S]{0,40}?-alpha/,
  'rail 底部显示 v{VERSION_NAME}-alpha');
must('UX-14 五项导航', rootScreen, /NavTab\("home", "启动"[\s\S]{0,400}"more", "更多"/,
  '导航项顺序：启动 / 下载 / 设置 / 个性化 / 更多');
must('UX-14 不用 Material NavigationRail', rootScreen, /private fun NavRail\(/,
  '自绘 NavRail（Material NavigationRail 自带胶囊选中背景，不符合定案）');
must('UX-14 无底部导航栏', rootScreen, /^\s*NavHost\(/m, '根布局应是 Row(rail + NavHost)');
mustNot('UX-14 已移除 NavigationBar', rootScreen, /NavigationBar(Item)?\(/, '不应再用底部 NavigationBar');
must('UX-14 六个路由', rootScreen,
  /composable\("home"\)[\s\S]{0,1200}?composable\("instances"\)[\s\S]{0,600}?composable\("downloads"\)[\s\S]{0,600}?composable\("settings"\)[\s\S]{0,600}?composable\("personalize"\)[\s\S]{0,600}?composable\("more"\)/,
  'home / instances / downloads / settings / personalize / more 六个 destination');
must('UX-14 版本页可返回', instances, /fun InstancesScreen\(container: AppContainer, onBack: \(\(\) -> Unit\)\? = null\)/,
  'InstancesScreen 需要可选 onBack（子页面形态）');
must('UX-14 返回图标', instances, /ArrowBack/, '子页面 TopAppBar 要有 ArrowBack');
must('UX-14 rail 让开刘海', rootScreen, /WindowInsets\.safeDrawing/,
  'rail 要 windowInsetsPadding(safeDrawing)');

// —— UX-15 蓝白配色 ——
must('UX-15 品牌主蓝', theme, /0xFF1E5EFF/, '主蓝 #1E5EFF');
must('UX-15 浅色背景', theme, /0xFFF4F8FF/, '浅色背景起点 #F4F8FF');
must('UX-15 卡片边框', theme, /0xFFE3EAF5/, '卡片 1dp 边框 #E3EAF5');
must('UX-15 危险色', theme, /0xFFEF4444/, '危险色 #EF4444');
must('UX-15 深色背景保留', theme, /0xFF0E1116/, '深色背景 #0E1116（游戏内 HUD 必须深色）');
must('UX-15 主色可换', theme, /private fun lightScheme\(accent: Color\)/, 'lightScheme(accent) 参数化');
must('UX-15 onPrimary 按亮度', theme, /accent\.luminance\(\)/, 'onPrimary 按主色亮度选黑/白字');
must('UX-15 卡片容器色补齐', theme, /surfaceContainerHighest = Color\(0xFFE8F0FF\)/,
  'Card 默认容器色是 surfaceContainerHighest，不显式给值会掉回 M3 淡紫');
must('UX-15 chip 选中色', theme, /secondaryContainer = lerp\(accent, Color\.White, 0\.88f\)/,
  'FilterChip 选中态吃 secondaryContainer，必须跟着主色走');

// —— UX-18 个性化 ——
must('UX-18 Prefs 存主题', prefs, /"theme"/, 'SharedPreferences 键 theme');
must('UX-18 Prefs 存主色', prefs, /"accent"/, '键 accent');
must('UX-18 Prefs 存动效', prefs, /"animations"/, '键 animations');
must('UX-18 默认浅色', prefs, /THEME_LIGHT\) \?: THEME_LIGHT/, '默认值应是 THEME_LIGHT');
must('UX-18 Prefs 进程级单例', app, /val uiPrefs: Prefs = Prefs\(app\)/, 'AppContainer 里放 uiPrefs');
must('UX-18 主题接到 Activity', main, /prefs\.darkTheme\(systemDark\)/,
  'MainActivity 用 Prefs 决定 darkTheme');
must('UX-18 主色接到 Activity', main, /Prefs\.accentColor\(prefs\.accent/,
  'MainActivity 用 Prefs.accentColor 取主色');
must('UX-18 动效开关下发', main, /LocalAnimationsEnabled provides prefs\.animations/,
  'CompositionLocalProvider(LocalAnimationsEnabled provides ...)');
must('UX-18 动效开关定义', motion, /val LocalAnimationsEnabled = staticCompositionLocalOf/,
  'Motion.kt 定义 LocalAnimationsEnabled');
must('UX-18 关动画立刻完成', motion, /if \(!enabled\)[\s\S]{0,120}?snapTo\(1f\)/,
  'EnterFromBottom 在关闭动画时直接落到终态');
must('UX-18 四组设置', personalize, /SectionCard\("主题"[\s\S]{0,8000}?SectionCard\("主色调"[\s\S]{0,8000}?SectionCard\("动效"[\s\S]{0,8000}?SectionCard\("游戏内 HUD"/,
  '主题 / 主色调 / 动效 / 游戏内 HUD 四组');
must('UX-18 实时预览', personalize, /private fun PreviewCard\(/, '右侧预览卡');
must('UX-18 HUD 轮盘尺寸', padPrefs, /var actionPadSizeDp: Int/, 'PadPrefs 要有 actionPadSizeDp');
must('UX-18 HUD 位置预设', padPrefs, /fun setActionPadCorner\(left: Boolean\)/, '左下/右下预设');
must('UX-18 HUD 尺寸进游戏', gameActivity, /prefs\.actionPadSizeDp \* density/,
  'GameActivity 的轮盘外框用 prefs.actionPadSizeDp');

// —— 下载页：横屏排版 ——
mustNot('下载页不用 TopAppBar', downloads, /TopAppBar\(/,
  '横屏可用高约 375dp，64dp 的 TopAppBar 比内容还贵，应改成一行紧凑标题');
must('下载页标题一行', downloads, /"下载"[\s\S]{0,300}?typography\.headlineSmall/,
  '标题用 headlineSmall 并排挨着版本信息');
must('下载页统计进标题行', downloads, /summary \?: "正在拉取版本清单…"/,
  '「最新 X · N 个版本」要显示在标题行，不能另占一行');
must('下载页整页滚动', downloads, /item\(key = "__header__"\)/,
  '版本统计与搜索框要作为 LazyColumn 的第 0 项，跟列表一起滚走');
must('下载页头部随滚动淡出', downloads, /graphicsLayer\s*\{[\s\S]{0,200}?alpha = headerAlpha/,
  '头部要用 graphicsLayer 按滚动距离淡出（draw 阶段读 state，不逐帧重组）');
must('下载页搜索框不用浮动 label', downloads, /placeholder = \{ Text\("搜版本号/,
  'label 会额外占 16dp 并让输入框长到 72dp，改用 placeholder');

// —— 下载页：附属内容（模组 / 光影 / 材质 / 地图）——
must('下载页五个分类', downloads, /VERSION\("版本"[\s\S]{0,260}?MAP\("地图"/,
  '分类应含 版本 / 模组 / 光影 / 材质 / 地图');
must('下载页按分类切内容', downloads, /ContentTab\(kind = kind, instance = target/,
  '非版本分类交给 ContentTab(kind, instance)');
must('下载页目标版本可选', downloads, /DropdownMenu\(expanded = menuOpen/,
  '内容要装进某个已装版本，必须有目标版本选择器');
must('下载页读已装实例', downloads, /container\.instanceStore\.instances\.collectAsState\(\)/,
  '目标版本来自 InstanceStore，不能另存一份');
must('下载页入口传容器', rootScreen, /DownloadsScreen\(\s*[\s\S]{0,80}?container = container/,
  'RootScreen 要把 AppContainer 传给下载页');
must('内容分栏按类目搜索', contentTab, /ModrinthClient\.searchProjects\(/, '走 searchProjects(type=…)');
must('内容分栏装到目标版本', contentTab, /ContentInstaller\.install\(/, '安装落到目标版本目录');
must('内容分栏无版本引导', contentTab, /"还没有版本"/, '没有版本时给去创建版本的入口');
must('内容落点 mods', contentInstaller, /ProjectType\.MOD, ProjectType\.MAP -> File\(instanceDir, "mods"\)/,
  '模组与地图（worldgen 模组）都进 mods/');
must('光影落点 shaderpacks', contentInstaller, /ProjectType\.SHADER -> File\(instanceDir, "shaderpacks"\)/,
  '光影是 zip，进 shaderpacks/');
must('材质落点 resourcepacks', contentInstaller, /ProjectType\.RESOURCE_PACK -> File\(instanceDir, "resourcepacks"\)/,
  '材质是 zip，进 resourcepacks/');
must('搜索按类目拼 facets', modrinth, /"project_type:" \+ type\.facet/,
  'facets 必须按类目拼，不能写死成 mod');
must('地图走 worldgen', modrinth, /MAP\("mod", "worldgen"\)/,
  'Modrinth 没有 world 类型，地图用 mod + worldgen 近似');
must('下载页搜索框不用浮动 label', downloads, /placeholder = \{ Text\("搜版本号/,
  'label 会额外占 16dp 并让输入框长到 72dp，改用 placeholder');

// —— 下载页：点版本进安装页（PCL 式安装预览）——
const versionInstall = read('app/src/main/java/dev/mineport/launcher/ui/downloads/VersionInstallScreen.kt');
must('点版本进安装页', downloads, /AnimatedContent\([\s\S]{0,200}?targetState = pending/,
  '版本行点了要进安装页，不是直接弹确认框');
must('安装页有版本名输入', versionInstall, /BasicTextField\([\s\S]{0,900}?"版本名称"/,
  '要能改版本名（做进预览卡里，省横屏高度）');
must('安装页列 Minecraft 本体', versionInstall, /title = "Minecraft"/, '清单第一行是本体');
must('安装页可选 Fabric', versionInstall, /title = "Fabric"/, 'Fabric 行可选 loader 版本');
must('安装页列 Fabric 版本', versionInstall, /FabricLoaderInstaller\.listLoaders\(/,
  'loader 版本要从 Fabric meta 拉，不能用默认值糊过去');
must('安装页开始安装按钮', versionInstall, /Text\(if \(busy\) "安装中…" else "开始安装"\)/,
  '底栏要有开始安装');
must('安装页先装原版再装加载器', versionInstall,
  /if \(!vanillaComplete\(context\.filesDir, version\.id\)\)[\s\S]{0,3200}?FabricLoaderInstaller\.install\(/,
  '原版没装要先装本体，再装 Fabric');
must('安装页落成实例', versionInstall, /container\.instanceStore\.upsert\(instance\)/,
  '装完要建版本记录，否则下载页目标里看不到');
must('安装页跳过已装原版', versionInstall, /vanillaComplete\(context\.filesDir, version\.id\)/,
  '已经装过原版时不该重复下 200MB');

// —— 更多页 ——
must('更多页版本管理', more, /"版本管理"/, '更多页要有版本管理入口');
must('更多页诊断入口', more, /"诊断与日志"/, '更多页要有诊断入口');
must('更多页关于信息', more, /AboutCard\(container\.deviceProfile\)/, '更多页展示设备画像');

// —— UX-20 动效令牌 ——
must('动效四档时长', motion, /MicroMs = 120[\s\S]{0,200}?SmallMs = 180[\s\S]{0,200}?MediumMs = 260[\s\S]{0,200}?LargeMs = 340/,
  'UX-20 时长表：micro 120 / small 180 / medium 260 / large 340');
must('页面转场用 medium', motion, /ScreenMs = MediumMs/, '页面切换统一走 260ms，不各写各的');
must('按压弹簧阻尼 0.8', motion, /PressSpring = spring<Float>\(dampingRatio = 0\.8f/,
  'UX-20：轻微回弹不晃，阻尼 0.8');
must('强调曲线 EaseOutCubic', motion, /val EaseOutCubic = CubicBezierEasing\(/, '数值滚动要强调曲线');
must('rail 选中图标 1.1', rootScreen, /targetValue = if \(selected\) 1\.1f else 1f/, 'UX-20：图标 1.0 → 1.1');
must('rail 蓝条高度动画', rootScreen, /animateDpAsState\([\s\S]{0,200}?26\.dp else 0\.dp/,
  'UX-20：3dp 蓝条高度动画，不是硬跳');
const emptyState = read('app/src/main/java/dev/mineport/launcher/ui/components/EmptyState.kt');
must('空状态图标弹性入场', emptyState, /spring\(dampingRatio = 0\.62f[\s\S]{0,1200}?0\.375f/,
  'UX-20：空状态图标 24dp → 64dp 弹性入场');
must('动效关掉即终态', motion, /if \(!enabled\) \{[\s\S]{0,80}?snapTo\(1f\)/,
  '关掉动效后不能停在 0 透明度');

// —— 顶栏压缩：四页都不用 TopAppBar，改用 44dp 的 PageHeader ——
const pageHeader = read('app/src/main/java/dev/mineport/launcher/ui/components/PageHeader.kt');
const settings = read('app/src/main/java/dev/mineport/launcher/ui/settings/SettingsScreen.kt');
must('PageHeader 存在', pageHeader, /fun PageHeader\(/, '四页共用的紧凑标题行');
must('PageHeader 用 headlineSmall', pageHeader, /style = MaterialTheme\.typography\.headlineSmall/,
  '标题字号跟 TopAppBar 一致，只是行高更紧');
must('PageHeader 垂直内边距 6dp', pageHeader, /top = 6\.dp[\s\S]{0,40}?bottom = 2\.dp/,
  'UX-14：横屏一行 44dp，比 TopAppBar 的 64dp 省 20dp');
for (const [label, src] of [['设置', settings], ['个性化', personalize], ['更多', more], ['版本', instances]]) {
  mustNot(`${label}页不用 TopAppBar`, src, /TopAppBar\(/,
    'TopAppBar 在横屏吃掉一整行，四页统一换成 PageHeader');
  must(`${label}页用 PageHeader`, src, new RegExp('PageHeader\\('), '四页统一走 PageHeader');
}
must('设置页标题固定内容滚动', settings,
  /PageHeader\("设置"\)[\s\S]{0,240}?weight\(1f\)[\s\S]{0,200}?verticalScroll/, '标题不跟着内容滚走');
must('版本页标题行带返回', instances, /leading = if \(onBack == null\)/, 'onBack 为空时不显示返回');
must('版本页导入按钮进标题行', instances, /actions = \{[\s\S]{0,200}?"导入目录"/, '三个导入入口塞进行内 actions');
// —— UX-16 首页三栏 ——
const home = read('app/src/main/java/dev/mineport/launcher/ui/home/HomeScreen.kt');
must('首页用 PageHeader', home, /PageHeader\([\s\S]{0,80}?title = "启动"/, 'UX-16：标题行与 rail 对齐');
must('首页左右两栏', home, /weight\(1\.15f\)[\s\S]{0,900}?GalleryPane\([\s\S]{0,400}?weight\(0\.85f\)/,
  'UX-16：左主角卡 1.15、右版本画廊 0.85');
must('首页封面吃剩余高度', home, /Cover\(instance, Modifier\.weight\(1f\)\)/,
  '横屏 375dp 高：封面必须让剩余空间给按钮和准备度 chip');
must('首页封面有最小高度', home, /heightIn\(min = 104\.dp\)/, '让完了也不能塌成一条');
must('首页封面用主色渐变', home, /Brush\.linearGradient\(/, '不依赖网络封面图，先按主题色生成');
must('首页加载器色块', home, /Loader\.FABRIC -> Color\(0xFFE8C9A0\)[\s\S]{0,400}?Loader\.VANILLA -> Color\(0xFFA0A8B4\)/,
  '加载器在列表里要一眼能分辨');
must('首页准备度三 chip', home, /"\+ 装 Fabric"[\s\S]{0,900}?"\+ 加光影"[\s\S]{0,500}?"轮盘 ✓"/,
  'UX-16：模组/光影/轮盘三连，未就绪时变成行动号召');
must('首页版本画廊两列', home, /LazyVerticalGrid\([\s\S]{0,160}?GridCells\.Fixed\(2\)/, '右栏是网格');
must('首页新建版本入口', home, /NewCard\(onClick = onDownload\)/, '最后一格进下载页');
must('首页扫准备度', home, /fun scanReady\([\s\S]{0,900}?shaderpacks/, '设备信息挪到更多页，首页只留准备度扫描');
must('首页启动走 GameActivity', home, /GameActivity\.intent\(context, hero\.id\)/, '启动入口只有一个，别绕回旧路径');
must('RootScreen 传下载入口', rootScreen, /onOpenDownloads = \{ navigateTab\("downloads"\) \}/, '「+ 装 Fabric」要能跳到下载页');

// —— UX-17 下载页分类完善：内容搜索分页 ——
must('搜索支持 offset', modrinth, /offset: Int = 0/, 'UX-17：加载更多靠 offset，不能只吃第一页');
must('URL 拼 offset', modrinth, /&limit=\$limit&offset=\$offset/, 'Modrinth search 的 offset 从 0 起');
must('每页 20 条', contentTab, /private const val PAGE_SIZE = 20/, '与 Modrinth 默认 limit 对齐');
must('加载更多按钮', contentTab, /Text\("加载更多（已有 "/, '滑到底再决定要不要下一页，省流量');
must('追加按 project_id 去重', contentTab, /val known = hits\.mapTo\(HashSet\(\)\) \{ it\.project_id \}[\s\S]{0,200}?known\.add\(it\.project_id\)/,
  '服务端排序会抖，同一项目可能跨页重复');
must('到底有提示', contentTab, /"共 " \+ hits\.size \+ " 条，到底了"/, '没有更多时要明确收尾，不能一直转圈');
must('换关键词重置列表', contentTab, /hits = emptyList\(\)[\s\S]{0,400}?searchProjects\(/, '新搜索必须清空旧页，否则 offset 会错位');

// —— UX-19 .mptheme 主题包 ——
const themePack = read('app/src/main/java/dev/mineport/launcher/ui/theme/ThemePack.kt');
const motionStage = read('app/src/main/java/dev/mineport/launcher/ui/motion/MotionStage.kt');
const commandBlock = read('app/src/main/java/dev/mineport/launcher/ui/motion/CommandBlock.kt');
const propOverlay = read('app/src/main/java/dev/mineport/launcher/ui/motion/PropOverlay.kt');
const versionInstallScreen = read('app/src/main/java/dev/mineport/launcher/ui/downloads/VersionInstallScreen.kt');
must('主题包模型', themePack, /@Serializable[\s\S]{0,80}?data class ThemePack\(/, 'UX-19：主题包是一个可序列化的清单');
must('主题包扩展名', themePack, /const val EXTENSION = "\.mptheme"/, '对外约定 .mptheme');
must('主题包是 zip', themePack, /ZipOutputStream\([\s\S]{0,4000}?ZipInputStream\(/, '以后要塞预览图/字体，json 直接当文件不够');
must('清单文件名 theme.json', themePack, /private const val MANIFEST = "theme\.json"/, '包内约定');
must('允许子目录清单', themePack, /substringAfterLast\('\/'\) == MANIFEST/, '别人打包常多套一层文件夹');
must('主题包校验', themePack, /fun problem\(pack: ThemePack\): String\?/, '格式版本/尺寸/透明度越界要拦');
must('主题包应用写 HUD', themePack, /padPrefs\.actionPadSizeDp = pack\.padSizeDp[\s\S]{0,120}?padPrefs\.actionPadAlpha = pack\.padAlpha/,
  '主题包一起带轮盘外观');
must('导出走 SAF', personalize, /ActivityResultContracts\.CreateDocument\(ThemePackStore\.MIME\)/, '不写死私有目录，用户能选保存位置');
must('导入走 SAF', personalize, /ActivityResultContracts\.OpenDocument\(\)/, '能直接从聊天软件/网盘选');
must('导入后刷新 HUD 镜像', personalize, /onApplied = \{[\s\S]{0,300}?hudSizeDp = padPrefs\.actionPadSizeDp/, 'PadPrefs 没有 Compose 状态，要手动同步');
must('自定义主色解析', prefs, /fun parseHex\(hex: String\): androidx\.compose\.ui\.graphics\.Color\?/, '主题包可以带任意颜色，不限于五个预设');
must('自定义主色回写', prefs, /fun toHex\(color: androidx\.compose\.ui\.graphics\.Color\): String/, '导出时要把当前色写成 #RRGGBB');
must('选预设清掉自定义', prefs, /accentCustom = null[\s\S]{0,120}?remove\(KEY_ACCENT_CUSTOM\)/, '否则个性化页会同时出现两个选中');
must('MainActivity 传自定义色', main, /Prefs\.accentColor\(prefs\.accent, prefs\.accentCustom\)/, '自定义色要真的进主题');
must('个性化页有自定义色位', personalize, /prefs\.accentCustom\?\.let \{ hex ->/, '导入任意色后要能看到并保留它');

// ── UX-22 T1：命令方块动画宿主 ─────────────────────────────
must('UX-22 动画宿主', motionStage, /class MotionStage\(/, '四层并行共用一个动画值容器');
must('换事件取消旧事件', motionStage, /private val mutex = MutatorMutex\(\)[\s\S]{0,2600}?mutex\.mutate/, '可打断靠 MutatorMutex，不靠手写取消');
must('方块动画值齐全', motionStage, /val blockY = Animatable\(0f\)[\s\S]{0,400}?val blockMaterial = Animatable\(0f\)/, '位移/缩放/旋转/材质都要能单独驱动');
must('碎裂与丝带预留', motionStage, /val propProgress = Animatable\(0f\)[\s\S]{0,400}?val shatter = Animatable\(0f\)/, 'T5/T6 直接接值，不用改宿主');
must('撞击用 spring 回弹', motionStage, /spring\(dampingRatio = 0\.30f, stiffness = 1100f\)/, '过冲一次比 tween 更像被撞');
must('白闪用关键帧', motionStage, /keyframes \{[\s\S]{0,300}?220/, '只有单帧级别的视觉才用关键帧');
must('关动效直接落终态', motionStage, /if \(reduceMotion\) \{[\s\S]{0,200}?snapTo/, '同一个入口，不做第二套逻辑');
must('逻辑阶段只做展示', motionStage, /var stage by mutableStateOf\(MotionStageState\.Idle\)/, 'State 只表达阶段，动画值走 Animatable');
must('事件枚举', motionStage, /enum class MotionIntent \{[\s\S]{0,200}?TabImpact/, 'T1 先接导航撞击');
must('方块纯 Canvas 绘制', commandBlock, /fun DrawScope\.drawCommandBlock\([\s\S]{0,200}?accent: Color,[\s\S]{0,60}?material: Float,[\s\S]{0,60}?flash: Float/, '禁止切图，40dp→160dp 不糊');
must('等距三面', commandBlock, /val top = Path\(\)\.apply \{[\s\S]{0,600}?val right = Path\(\)\.apply/, '顶面菱形 + 左右侧面');
must('颜色跟主色', commandBlock, /lerp\(base, accent, material \* 0\.8f\)/, '唤醒程度由材质值控制');
must('动画只进 graphicsLayer', commandBlock, /graphicsLayer \{[\s\S]{0,300}?stage\.blockScale\.value/, '绘制阶段读 state，不触发重组');
mustNot('禁止重度模糊', commandBlock, /\.blur\(/, '模糊用径向渐变叠色替代');
mustNot('禁止第三方动画库', motionStage, /Lottie|WebView|ExoPlayer/, '只用 Compose 动画 API');
must('动画长在图标上', rootScreen, /RailGlyphIcon\([\s\S]{0,200}?stage = stage/, 'rail 图标本身就是动画载体');
must('点 tab 只压缩图标', rootScreen, /stage\.play\(MotionIntent\.TabImpact, tab\.glyph\)/, '道具动画撤掉后只留图标压缩+白闪');
mustNot('不再飞道具', rootScreen, /PropOverlay\(/, 'PropOverlay 已从外壳移除');
must('图标压缩与白闪仍在', glyph, /stage\.blockScale\.value/, '撞击反馈靠 scale + flash');
mustNot('rail 不再挂独立方块', rootScreen, /CommandBlock\(/, '方块已从 rail 移除');
must('导航触发撞击', rootScreen, /stage\.play\(MotionIntent\.TabImpact, tab\.glyph\)/, '点哪一项，哪一项的图标压缩+白闪');
// ── UX-22 T2：rail 拖拽 / 惯性 / 吸附 ─────────────────────
must('rail 可拖拽', rootScreen, /pointerInput\(maxPullPx\)[\s\S]{0,200}?detectVerticalDragGestures/, '橡皮筋物理要不依赖列表滚动容器');
must('拖 48dp 到满量程', rootScreen, /val maxPullPx = with\(density\) \{ 48\.dp\.toPx\(\) \}/, '太小会把点击误判成拖拽');
must('松手按速度弹回', rootScreen, /tracker\.calculateVelocity\(\)\.y \/ maxPullPx[\s\S]{0,80}?settleRail\(v \* 0\.35f\)/, '惯性方向要跟手指走');
must('惯性走 initialVelocity', motionStage, /initialVelocity = velocity/, 'spring() 本身没有速度参数，速度要给 animateTo');
mustNot('不用 animateDecay', motionStage, /animateDecay/, '吸附目标已知，decay 再 animateTo 会速度断点');
must('松手后落地抖动', motionStage, /railPull\.animateTo\([\s\S]{0,900}?blockScale\.animateTo\(0\.96f/, '先弹回再抖一下，才有「落地」感');
must('方块跟着下坠', commandBlock, /translationY = stage\.railPull\.value \* 14\.dp\.toPx\(\)/, '方块是导航的载体，要跟着被拽');
must('rail 橡皮筋位移', rootScreen, /translationY = stage\.railPull\.value \* 8\.dp\.toPx\(\)/, '整列只动 8dp，是拉橡皮筋不是滚动');
// ── UX-22 T3：道具撞击（下载箭头 / 设置齿轮）─────────────
must('道具层是独立 overlay', propOverlay, /fun PropOverlay\([\s\S]{0,400}?Canvas\(modifier\.fillMaxSize\(\)\)/, '道具跨度远超方块那 42dp，画进方块会被裁掉');
must('箭头纯 Path 绘制', propOverlay, /val path = Path\(\)\.apply \{[\s\S]{0,300}?lineTo\(tipX \+ len \* 0\.56f/, '禁止用切图，箭头要跟主色走');
must('齿轮 8 齿', propOverlay, /val points = 32/, '32 个采样点每 4 个交替半径 = 8 齿');
must('齿轮扣合旋转', propOverlay, /rotate\(degrees = -45f \+ 45f \* p/, '从斜插转到对正才是「扣合」');
must('齿轮中心挖孔', propOverlay, /PathOperation\.Difference/, 'overlay 是透明的，挖孔不能用背景色盖');
must('冲入用减速曲线', motionStage, /CubicBezierEasing\(0\.1f, 0\.9f, 0\.2f, 1f\)/, '前 60% 走完 90% 距离，撞前减速才有重量');
must('撞击后道具弹开', motionStage, /propRecoil\.animateTo\(1f/, '被顶回来才有反作用力');
must('道具用枚举而不是位图', motionStage, /enum class MotionProp \{ None, Arrow, Gear, Brush \}/, '以后加刷子/丝带只需加枚举值');
must('方块位置上报给 overlay', commandBlock, /coords\.boundsInRoot\(\)\.center/, 'overlay 要知道往哪儿飞');
mustNot('道具不用 ImageVector', propOverlay, /ImageVector|painterResource/, '矢量图也要 Canvas 手绘');
// ── UX-22 T4：个性化刷子 + 材质逐段显现 ─────────────────
must('五个图标枚举', glyph, /enum class RailGlyph \{ Play, Download, Settings, Palette, More \}/, '图标全部自绘');
must('齿轮 32 采样点', glyph, /val points = 32/, '8 齿靠 32 点采样');
must('调色板挖孔', glyph, /PathOperation\.Difference/, '圆盘挖孔 + 笔尖缺口');
must('材质用 clipRect 刷出', glyph, /clipRect\(right = size\.width \* material\)/, '从左到右露出主色版');
must('动画值在 draw 阶段读', glyph, /graphicsLayer \{[\s\S]{0,240}?stage\.blockScale\.value/, '不逐帧重组');
must('刷子是独立枚举', motionStage, /enum class MotionProp \{ None, Arrow, Gear, Brush \}/, '刷子和箭头/齿轮共用一套 overlay');
must('刷子与材质同源同步', motionStage, /launch \{ blockMaterial\.animateTo\(1f, tween\(Motion\.MediumMs, easing = LinearEasing\)\) \}/, '刷到哪亮到哪，两条时间轴必须一致');
must('材质用 clipRect 裁切', commandBlock, /clipRect\(right = size\.width \* mat\)/, '免逐像素混合，O(1) 裁切');
must('底层保留命令方块原色', commandBlock, /drawCommandBlock\(accent = accent, material = 0f, flash = flash\)/, '刷不到的地方还得是绿的');
must('刷柄斜 18 度', propOverlay, /rotate\(degrees = 18f, pivot = Offset\(x, y\)\)/, '正着画像块橡皮');
must('刷完方块轻抬', motionStage, /blockScale\.animateTo\(1\.03f, tween\(90, easing = Motion\.Ease\)\)/, '刷完要"活"过来一下');
mustNot('材质不做模糊过渡', commandBlock, /Modifier\.blur|RenderEffect/, '红线：禁重度 blur');
// ── UX-22 T5：进子目录时方块碎裂 + 粒子爆开 ──────────────
must('子目录走统一入口', rootScreen, /fun openInstances\(\) \{[\s\S]{0,200}?stage\.play\(MotionIntent\.Shatter\)/, '三处入口都要碎，收敛成一个函数才不会漏');
must('碎裂先播再导航', rootScreen, /stage\.play\(MotionIntent\.Shatter\)\s*\r?\n\s*navController\.navigate\("instances"\)/, '方块是单例，跨页面继续播');
must('粒子由单一 t 驱动', propOverlay, /private fun DrawScope\.drawShards\(t: Float/, '12 条 Animatable 就是 12 次重组调度');
must('粒子抛物线', propOverlay, /0\.5f \* gravity \* local \* local/, '匀加速下坠才像碎块');
must('粒子错峰起步', propOverlay, /\(t - 0\.02f \* i\)\.coerceIn\(0f, 1f\)/, '同时起步像爆炸贴图');
must('碎裂有重力常数', propOverlay, /val gravity = 900f/, '像素/秒²，和 MotionMode 无关');
mustNot('碎裂不用粒子库', propOverlay, /ParticleSystem|confetti|lottie/i, '红线：全 Canvas 几何');
// ── UX-22 T6：Fabric 丝带缠绕唤醒材质 ────────────────────
must('丝带用 8 段贝塞尔近似椭圆', propOverlay, /val k = \(4\.0 \/ 3\.0 \* tan\(\(a2 - a1\) \/ 4\.0\)\)\.toFloat\(\)/, '标准圆弧公式，比直线段顺滑');
must('丝带分正反面', propOverlay, /val alpha = if \(back\) 0\.38f else 0\.92f/, '低 alpha 的背面段造缠绕错觉');
must('三条丝带错开 120 度', propOverlay, /0f\),\s*\r?\n\s*Triple\(13\.dp\.toPx\(\), Color\(0xFF22D3A6\), 120f\),\s*\r?\n\s*Triple\(15\.dp\.toPx\(\), Color\(0xFFE8C9A0\), 240f\)/, '三条才能包住图标');
must('丝带与材质同帧推进', motionStage, /launch \{ ribbonPhase\.animateTo\(360f, tween\(Motion\.LargeMs, easing = LinearEasing\)\) \}/, '转一圈的时间轴必须固定');
must('唤醒后材质保留', motionStage, /blockMaterial\.animateTo\(1f, tween\(Motion\.LargeMs, easing = Motion\.Ease\)\)/, '丝带消失但方块已亮，表示装上了');
must('动画宿主下发给子树', motionStage, /val LocalMotionStage = staticCompositionLocalOf<MotionStage\?> \{ null \}/, '深页不用层层传参');
must('选出 Fabric 就唤醒', versionInstallScreen, /motion\?\.play\(MotionIntent\.Awaken\)/, '选 loader = 方块被装上加载器');
mustNot('丝带不用渐变位图', propOverlay, /Bitmap|ImageBitmap/, '全 Canvas 矢量');
// ── Forge 1.20.1 安装器（install_profile 驱动） ───────────
const forgeInstaller = read('app/src/main/java/dev/mineport/launcher/install/ForgeInstaller.kt');
must('Forge 只支持首发组合', forgeInstaller, /SUPPORTED_MINECRAFT = "1\.20\.1"[\s\S]{0,120}?SUPPORTED_FORGE = "47\.2\.0"/, '先把一个组合做穿，再铺开');
must('Maven 坐标解析', forgeInstaller, /fun parseMaven\(raw: String\): MavenRef\?/, 'install_profile 里到处是 group:artifact:version[:classifier][@ext]');
must('Maven 布局落盘', forgeInstaller, /val relativePath: String/, 'libraries/ 必须按 Maven 布局，JVM classpath 才能直拼');
must('跳过 server processor', forgeInstaller, /private fun sideAllows\(sides: List<String>, side: String\): Boolean/, 'server 那几条只会白下载');
must('processor 入口映射', forgeInstaller, /startsWith\("net\.minecraftforge:binarypatcher:"\) -> "net\.minecraftforge\.binarypatcher\.ConsoleTool"/, '4 个工具的入口名是 install_profile 之外的约定');
must('data 坐标只算路径', forgeInstaller, /fun resolveDataVars\(/, 'PATCHED 这类是 processor 的输出，提前下载必然 404');
must('args 里的输入才下载', forgeInstaller, /if \(a\.startsWith\("\["\) && a\.endsWith\("\]"\)\) need\(/, 'mcp_config 的 mappings zip 只出现在 args 里');
must('Central 回退', forgeInstaller, /CENTRAL_MAVEN = "https:\/\/repo1\.maven\.org\/maven2\/"/, 'guava/commons-io 只在 Central');
must('校验打补丁结果', forgeInstaller, /staged\.profile\.data\["PATCHED_SHA"\]/, '静默产出坏 jar 是最难查的失败模式');
must('processor 失败即停', forgeInstaller, /if \(code != 0\) \{[\s\S]{0,600}?error\(/, '后面步骤依赖前面输出');
// ---------- Forge 安装执行器（Android 侧） ----------
const forgeJvm = read('app/src/main/java/dev/mineport/launcher/install/ForgeJvmRunner.kt');

must('Forge processor 跑在进程内 JVM', forgeJvm, /class ForgeJvmRunner\([\s\S]{0,1800}?: ForgeInstaller\.ProcessorRunner/, 'install_profile 的 6 个工具要用 HotSpot 跑');
must('Forge classpath 扫全量 libraries', forgeJvm, /walkTopDown\(\)[\s\S]{0,160}?extension\.equals\("jar"/, '安装期工具与运行时库位置由 profile 决定');
must('Forge 复用游戏的 JVM 配置', forgeJvm, /useFclLwjgl = true/, '装完同一台 JVM 要能直接跑游戏');
must('Forge processor 调 runMainClass', forgeJvm, /JvmLauncher\.runMainClass\(job\.mainClass/, '');
must('Forge 安装前先解包运行时', versionInstallScreen, /RuntimeStager\.ensure\(context, runtimeRoot\)/, '没 libjvm 就跑不了 processor');
must('Forge 安装拒绝复用脏 JVM', versionInstallScreen, /JvmLauncher\.nativeRuntimeVersion\(\)/, 'classpath 建好就改不了');
must('Forge 安装走 ForgeInstaller.install', versionInstallScreen, /ForgeInstaller\.install\(/, '');
must('Forge 行可选且写死首发版本', versionInstallScreen, /loader == Loader\.FORGE -> "已选 " \+ ForgeInstaller\.SUPPORTED_FORGE/, '');
must('patched jar 路径可正推', forgeInstaller, /fun patchedJar\(rootDir: File\): File\?/, '启动 classpath 要先于 stage 引用它');
must('installer 地址由常量拼出', forgeInstaller, /fun installerUrl\(\): String/, '');
// ---------- Forge 启动路径 ----------
const mcLauncher = read('app/src/main/java/dev/mineport/launcher/game/MinecraftLauncher.kt');
const jvmLauncher = read('app/src/main/java/dev/mineport/launcher/jvm/JvmLauncher.kt');

must('启动计划带 JVM 参数', mcLauncher, /val jvmArgs: List<String> = emptyList\(\)/, 'Forge 的 -p 只能在建 JVM 时给');
must('展开 arguments.jvm', mcLauncher, /fun buildJvmArgs\(chain: List<VersionJson>/, '原版没有这一段，Forge 有 16 条');
must('替换 library_directory', mcLauncher, /\\\$\{library_directory\}" to librariesDir\.absolutePath/, 'module path 要指到本地 libraries');
must('替换 classpath_separator', mcLauncher, /\\\$\{classpath_separator\}" to File\.pathSeparator/, '');
must('替换 version_name', mcLauncher, /\\\$\{version_name\}" to versionId/, 'ignoreList 里要用它');
must('未替换的占位符整条丢弃', mcLauncher, /filterNot \{ it\.contains\("\\\$\{"\) \}/, '');
must('JVM 规格接收额外参数', jvmLauncher, /val extraJvmArgs: List<String> = emptyList\(\)/, '');
must('额外参数进 options', jvmLauncher, /addAll\(spec\.extraJvmArgs\)/, '');
must('游戏启动透传 jvmArgs', gameActivity, /extraJvmArgs = plan\.jvmArgs/, '');
must('patched jar 落到版本目录', forgeInstaller, /versions\/\$id"\).apply \{ mkdirs\(\) \}[\s\S]{0,700}?versionJar/, 'MinecraftLauncher 只认 versions/<id>/<id>.jar');
must('安装 JVM 抄 Forge 的 jvm 参数', forgeJvm, /override fun attach\(staged: ForgeInstaller\.Staged\)/, '装完同一台 JVM 要能跑 Forge');
// ---------- Forge 安装诊断 ----------
must('processor 带序号', forgeInstaller, /data class ProcessorRun\([\s\S]{0,120}?val index: Int/, '日志文件按序号分开');
must('失败时带输出尾部', forgeInstaller, /fun logTail\(index: Int\): String\? = null/, '实现方决定能不能给');
must('输出尾部拼进报错', forgeInstaller, /--- 输出尾部 ---/, '退出码本身没法诊断');
must('每个 processor 一份日志', forgeJvm, /forge-processor-" \+ job\.index/, 'jni_bridge 只写异常文本，分开存才不会互相覆盖');
must('先建实例再装 Forge', versionInstall,
  /container\.instanceStore\.upsert\(draft\)[\s\S]{0,1200}?ForgeJvmRunner\(/,
  '安装 JVM 的 -Dfcl.game.dir 指向实例目录，属性建好后改不了');
must('安装 JVM 用实例目录', versionInstall,
  /gameDir = File\(context\.filesDir, "instances\/" \+ draft\.gameDirName\)/,
  '装完复用同一台 JVM 进游戏，目录必须已经是这台实例的');
must('装失败回滚实例记录', versionInstall, /instanceStore\.delete\(draft\.id\)/,
  '实例一存在首页就当成可启动版本');
must('runner 可接收实例目录与身份', forgeJvm,
  /private val gameDir: File = File\(rootDir, "instances\/forge-install"\)[\s\S]{0,200}?private val playerName: String/,
  '默认值只是兜底，真实调用要传实例的');

// ---------- UX-16 封面：等距命令方块 ----------
must('封面内立等距方块', home,
  /fun Cover\([\s\S]{0,2200}?drawCommandBlock\(/,
  '首页封面要复用 UX-22 的方块绘制，不是再画一套');
must('方块绘制可跨文件复用', commandBlock,
  /internal fun DrawScope\.drawCommandBlock\(/,
  'private 只能自己用，首页封面要能调');
must('方块绘制支持定位与缩放', commandBlock,
  /center: Offset = Offset\(size\.width \/ 2f, size\.height \/ 2f\)[\s\S]{0,120}?scale: Float = 1f/,
  '默认值要能覆盖全尺寸居中，封面才能摆在右下');
must('封面方块带主色材质', home,
  /material = 0\.55f[\s\S]{0,160}?scale = 0\.62f/,
  'material=0.55 让方块带一半主色，跟渐变封面呼应');
// ---------- Forge 重试不重下 ----------
must('库已落盘则跳过', forgeInstaller,
  /if \(target\.isFile && target\.length\(\) > 0L\) return Result\.success\(Unit\)/,
  'FileDownloader 只在给 sha1 时判已存在，库没有全量 sha1');
must('安装器已下则复用', forgeInstaller,
  /if \(installer\.isFile && installer\.length\(\) > 0L\) \{[\s\S]{0,200}?复用已下载的 Forge 安装器/,
  '5.9MB 重试没必要重拉');
// ---------- 内容分类：只看已装 ----------
must('已装数量就地汇总', contentTab, /val installedHere = remember\(hits, installedTick, kind, instanceDir\)/,
  'Modrinth 没有 installed 维度，只能在当前页结果里数');
must('筛选不发新请求', contentTab,
  /val shown = remember\(hits, installedTick, onlyInstalled, kind, instanceDir\)/,
  '勾选只影响渲染，不能重新搜一次');
must('列表渲染 shown', contentTab, /items\(shown, key = \{ it\.project_id \}\)/,
  '渲染 hits 会让开关看起来没生效');
must('筛空有专门空态', contentTab, /这一页里还没有已装的内容/,
  '空的沉默比空态更让人迷惑');
must('开关只在有已装时出现', contentTab,
  /if \(installedHere > 0\) \{[\s\S]{0,200}?只看已装/,
  '一条都没装时摆个开关是噪音');
// ---------- 内容卸载 ----------
must('能定位已装文件', contentInstaller,
  /fun installedFile\(instanceDir: File, type: ProjectType, slug: String\): File\?/,
  '卸载要先知道删哪个文件');
must('跳过未下完的 .part', contentInstaller, /!it\.name\.endsWith\("\.part"\)/,
  '删 .part 只会让下载看起来更奇怪');
must('只删 slug 命中的那一个', contentInstaller,
  /fun uninstall\([\s\S]{0,600}?file\.delete\(\)/,
  '前置是共用的，跟着删会连累别的模组');
must('卡片有卸载入口', contentTab, /if \(installed && onUninstall != null\)/,
  '能装就得能删');
must('卸载后刷新已装标记', contentTab,
  /fun uninstall\(hit: ModrinthHit\)[\s\S]{0,300}?installedTick \+= 1/,
  '不刷新的话按钮还停在「已装」');
// ---------- 删除版本：默认不动游戏目录 ----------
must('删除可带删文件开关', instanceStore,
  /suspend fun delete\(id: String, deleteFiles: Boolean = false\)/,
  '默认 false 是关键：删记录不该顺手清存档');
must('删目录按 gameDirName 拼', instanceStore,
  /"instances\/" \+ target\.gameDirName/,
  'id 是记录主键，目录名是历史遗留的 gameDirName');
must('先删文件再删记录', instanceStore,
  /deleteRecursively\(\)[\s\S]{0,200}?mutate \{ list -> list\.filterNot/,
  '目录删到一半失败时，记录还在，用户能重试');
must('删除对话框有复选框', instances, /Checkbox\(checked = deleteFiles/,
  '破坏性操作必须显式勾选');
must('勾选后文案变红', instances,
  /if \(deleteFiles\) MaterialTheme\.colorScheme\.error/,
  '存档不可恢复，视觉上要提示');
must('取消与关闭都复位', instances,
  /onDismissRequest = \{ pendingDelete = null; deleteFiles = false \}/,
  '不复位的话下次默认勾着，迟早误删');
// ---------- UX-19 内置预设 ----------
must('主题包提供内置预设', themePack, /fun presets\(\): List<ThemePack> = listOf\(/, '不想折腾文件的人也要能一键换');
must('预设三档', themePack, /"经典蓝"[\s\S]{0,600}?"暗夜绿"[\s\S]{0,600}?"暖阳橙"/, '三档够覆盖浅色/深色/暖色');
must('预设用预设主色而非硬编码 hex', themePack, /accent = Prefs\.ACCENT_/, '硬编码 hex 会让「主色」这套机制被绕过');
must('个性化页列预设', personalize, /ThemePackStore\.presets\(\)\.forEach/, '有预设没入口等于没做');
must('预设先校验再应用', personalize, /val reason = ThemePackStore\.problem\(pack\)[\s\S]{0,240}?ThemePackStore\.apply\(pack, prefs, padPrefs\)/, '坏预设不能半应用');
must('预设应用后刷新 HUD 镜像', personalize, /已应用预设：[\s\S]{0,120}?onApplied\(\)/, '轮盘尺寸/透明度改了要同步本地镜像');
// ---------- Forge 版本目录名必须与实例记录一致 ----------
must('Forge 目录名用 loaderVersion', forgeInstaller,
  /val id = loaderVersion\(\)\s*\n\s*val dir = File\(rootDir, "versions\/\$id"\)/,
  '目录名与实例上的 loaderVersion 不一致，启动时必报未安装');
must('Forge json 的 id 同步改写', forgeInstaller,
  /JsonPrimitive\(id\)\)\)\.toString\(\)/,
  'inheritsFrom 链里出现两个不同 id 会让版本查找错位');
must('安装期 JVM 也用同一 id', forgeJvm,
  /val id = ForgeInstaller\.loaderVersion\(\)/,
  '安装期与运行期的 ${version_name} 必须一致，否则 ignoreList 对不上');
must('旧版目录可兜底找回', forgeInstaller,
  /fun resolveInstalledId\(rootDir: File, minecraftVersion: String\): String\?/,
  'alpha 期间装过的人目录名是官方 id，不能让他们卡死');
must('启动前兜底一次', gameActivity,
  /resolveInstalledId\(filesDir, instance\.minecraftVersion\) \?: launchVersionId/,
  '只有目录不存在时才兜底，正常路径不受影响');
// ---------- 版本列表标「已装」 ----------
must('版本列表算已装集合', downloads,
  /val installedVersionIds: Set<String> = remember\(versionsTick\)/,
  '装了哪些版本只能扫 versions/，清单里没有这个信息');
must('已装按 json 存在判定', downloads,
  /File\(it, it\.name \+ "\.json"\)\.isFile/,
  '只有子目录没有 json 是半成品，不算已装');
must('版本行显示已装标记', downloads,
  /if \(version\.id in installed\) \{[\s\S]{0,400}?"已装"/,
  '列表里认不出已装版本，用户会重复点进去');
must('装完重算标记', downloads,
  /onDone = \{ created ->[\s\S]{0,160}?versionsTick\+\+[\s\S]{0,80}?Toast/,
  '不重算的话刚装完还是显示未装');

// ── 实例卡显示「最后游玩时间」 ──────────────────────────────────────────
must('实例卡显示最后游玩时间',
  instances,
  /lastPlayedEpochMs > 0L[\s\S]{0,200}?relativeTime\(instance\.lastPlayedEpochMs\)/,
  '没有时间的话，版本多了就分不清哪个是刚玩过的');
must('相对时间只到天，超过一周给日期',
  instances,
  /diff < 7L \* 86_400_000L[\s\S]{0,220}?SimpleDateFormat\("yyyy-MM-dd"/,
  '一个月前写「32 天前」不如直接给日期');
must('原版装完才跳过安装',
  versionInstall,
  /if \(!vanillaComplete\(context\.filesDir, version\.id\)\)/,
  '只看 <id>.json 会把下到一半的版本当成装完了');
must('完整判据含 client jar 与 assets index',
  versionInstall,
  /if \(!File\(dir, "\$versionId\.jar"\)\.isFile\) return false[\s\S]{0,400}?assets\/indexes\/\$indexId\.json/,
  '缺 jar 或缺 indexes 进游戏就是黑方块或直接崩');
must('缺库不再静默跳过',
  mcLauncher,
  /val missing = mutableListOf<String>\(\)[\s\S]{0,1200}?else missing \+= path/,
  'classpath 少一个 jar 就是 NoClassDefFoundError 黑屏，没有任何提示');
must('Forge 启动前拦缺库',
  mcLauncher,
  /missing\.isNotEmpty\(\) && mainClass\.contains\("bootstraplauncher"[\s\S]{0,400}?Result\.failure/,
  'Forge 主类链要求 classpath 完整，缺库必须说清楚而不是黑屏');
must('首次启动有进度提示',
  gameActivity,
  /private fun showSplash\(text: String\)[\s\S]{0,700}?0xFF0E1116/,
  '解包 182MB 运行时那几十秒，纯黑屏和卡死没有区别');
must('启动进度同时上屏',
  gameActivity,
  /private fun status\(text: String\) \{\s*\r?\n\s*Log\.i\(TAG, text\)\s*\r?\n\s*showSplash\(text\)/,
  'status 只写 logcat 等于没提示');
must('JVM 就绪后撤掉提示层',
  gameActivity,
  /is JvmStartResult\.Ready -> \{[\s\S]{0,400}?hideSplash\(\)/,
  '不撤的话提示层一直盖着游戏画面');
must('失败横幅顶掉提示层',
  gameActivity,
  /private fun showBanner\(text: String\) \{\s*\r?\n\s*runOnUiThread \{\s*\r?\n\s*hideSplash\(\)/,
  '两个覆盖层叠在一起会互相遮');

// ---- UX-20 平滑过渡（2026-11-29）----
must('下载页分类切换有过渡', downloads, /label = "downloadTab"/, '切 chip 内容整块换，没过渡会闪');
must('清单三态有交叉淡入', downloads, /label = "manifestState"/, 'loading→列表 直接替换太生硬');
must('安装页进出横向推入', downloads, /label = "installPage"/, '点版本/返回整页换，缺推入像闪屏');
must('安装页推入用 slideInHorizontally', downloads, /slideInHorizontally\(tween\(Motion\.MediumMs/, '横向位移才像翻页');
must('首页 hero 换实例交叉淡入', home, /label = "homeHero"/, '换实例时 hero 整块重画');
must('下载版本行有按压反馈', downloads, /pressScale\(pressSource\)/, '横屏点按面积大，缩一下手感更实');
must('内容行有按压反馈', contentTab, /Modifier\.fillMaxWidth\(\)\.pressScale\(pressSource\)/, '同上');

// ---- 性能档位（保留生态的智能调度） ----
must('三档枚举都在', perfProfile, /enum class PerfTier\(val label: String, val blurb: String\)[\s\S]{0,80}SMOOTH[\s\S]{0,40}BALANCED[\s\S]{0,40}QUALITY/, '用户只选一个词，不想逐项调');
must('流畅档渲染距离 6', perfProfile, /PerfTier\.SMOOTH -> PerfProfile\([\s\S]{0,120}renderDistance = 6/, '弱机先保帧');
must('画质档渲染距离 12', perfProfile, /PerfTier\.QUALITY -> PerfProfile\([\s\S]{0,120}renderDistance = 12/, '强机才放开');
must('画质档限帧 120', perfProfile, /PerfTier\.QUALITY -> PerfProfile\([\s\S]{0,160}maxFps = 120/, '主菜单不限帧会白烧 GPU');
must('低内存机推流畅档', perfProfile, /totalRamMB < 6144 -> PerfTier\.SMOOTH/, '6GB 以下别硬撑 8 区块');
must('开光影时画质降均衡', perfProfile, /wantShaders && base == PerfTier\.QUALITY\) PerfTier\.BALANCED/, '光影瓶颈在填充率');
must('GC 按内存选 G1', perfProfile, /totalRamMB >= 8192\) PerfProfile\.GcChoice\.G1/, '大堆 Serial 一停就半秒');
must('options 只覆盖九个键', perfProfile, /"renderDistance" to[\s\S]{0,700}"renderClouds" to/, '不碰按键绑定与资源包');
must('merge 保留原有行', perfProfile, /for \(i in lines\.indices\)[\s\S]{0,300}pending\.remove\(key\)/, '整文件重写会冲掉用户设置');
must('启动前写 options.txt', gameActivity, /GameOptions\.merge\(existing, perf\.optionMap\(\)\)/, '档位要落到游戏能读的地方');
must('启动计划带 gc 档位', gameActivity, /gc = perf\.gc/, 'JVM 创建后改不了 GC');
must('G1 时压 GC 停顿', jvmLauncher, /PerfProfile\.GcChoice\.G1 ->[\s\S]{0,120}MaxGCPauseMillis=20/, '世界加载最容易掉帧');
must('实例存档位字段', gameInstance, /val perfTier: String = "auto"/, '旧实例 json 缺字段要能读');
must('实例对话框可选档位', instances, /PerfTier\.entries\.forEach/, '入口放在能改后端的地方');
must('档位写回实例', instances, /perfTier = perfTier\?\.name\?\.lowercase\(\) \?: "auto"/, 'auto 要能存回去');
must('性能档位带分辨率缩放', perfProfile, /val resolutionScale: Float = 1f/, 'Smooth 档降分辨率是应用层减负，不动 shader');
must('SMOOTH 档 0.75', perfProfile, /resolutionScale = 0\.75f/, '像素数 -44%，比砍渲染距离见效快');
must('启动器按档缩放', gameActivity, /perf\.resolutionScale/, '用户手动设了分辨率就不缩放');
must('分辨率取偶', gameActivity, /and -2/, '部分驱动对奇数 framebuffer 报 GL_INVALID_VALUE');
const instanceHealth = read('app/src/main/java/dev/mineport/launcher/data/InstanceHealth.kt');
must('实例自检查版本配置', instanceHealth, /label = "版本配置"/, '缺 json 就启动不了');
must('实例自检查客户端 jar', instanceHealth, /label = "客户端 jar"/, '缺 jar 会 ClassNotFound');
must('实例自检查依赖库', instanceHealth, /label = "依赖库"/, 'libraries/ 缺失要重装');
must('资源索引读 assetIndex 块', instanceHealth, /assetIndex/, 'index 文件缺失会紫黑方块');
must('卡片挂红点', instances, /Icons\.Filled\.ErrorOutline/, '缺文件时卡片上要能看见');
must('点红点看详情', instances, /healthFor = instance/, '说明缺哪一项，而不是只说"不完整"');
const modCompat = read('app/src/main/java/dev/mineport/launcher/mod/ModCompat.kt');
must('GL33 关键字表', modCompat, /"sodium"/, 'Sodium 全家都要 3.3');
must('GL33 判断忽略大小写', modCompat, /lowercase\(\)/, 'slug 与标题混着匹配');
must('GL33 只提示不拦截', contentTab, /pendingGl = hit/, '先弹一次，用户坚持再装');
must('GL33 警告文案讲清代价', modCompat, /黑屏或进世界崩溃/, '要说"不是安装失败，是跑不起来"');
must('首页空态是引导卡', home, /FirstRunGuide\(/, '空首页不能只写"还没有版本"');
must('引导写清三步', home, /GuideStep\(\s*index = 3/, '第三步必须是"点启动游戏"');
must('引导给两个出口', home, /OutlinedButton\(onClick = onImport\)/, '已有整合包的用户要能导入');
must('自检看加载器库', instanceHealth, /loaderItem\(filesDir, instance\)/, 'Fabric/Forge 的启动库缺了要报');
must('自检按加载器分目录', instanceHealth, /libraries\/net\/fabricmc/, 'fabricmc / minecraftforge / neoforged 三套');
must('模组目录不算失败', instanceHealth, /还没有 mods\//, '没装过模组本来就没有 mods/');
const bridge = read('app/src/main/cpp/jni_bridge.cpp');
must('FPS 走符号拦截', bridge, /^EGLBoolean eglSwapBuffers\(EGLDisplay dpy, EGLSurface surface\)/m, '不 inline hook，不改系统库代码段');
must('FPS 转发给真函数', bridge, /dlsym\(RTLD_NEXT, "eglSwapBuffers"\)/, '拦下来必须转回去，否则黑屏');
must('FPS 每秒窗口', bridge, /elapsed >= 1000000000LL/, '一秒一统计，不做指数平滑');
must('FPS 有 native 出口', (await import('node:fs')).readFileSync('app/src/main/java/dev/mineport/launcher/game/NativeRenderer.kt','utf8'), /external fun nativeGetFps\(\): Int/, 'Kotlin 侧要能读到');
must('FPS 显示在角落', gameActivity, /FPS 未统计/, '拦截失败时说不知道，别显示 0');
const modCompat2 = read('app/src/main/java/dev/mineport/launcher/mod/ModCompat.kt');
must('按元数据认模组', modCompat2, /fabric\.mod\.json/, '文件名会骗人，元数据不会');
must('GL 兼容进体检', instanceHealth, /glItem\(filesDir, instance\)/, '自己拖 jar 进来的也要查');
must('GL 兼容列出模组名', instanceHealth, /bad\.joinToString/, '告诉用户是哪几个，好让人知道卸哪个');
const modsDialog = read('app/src/main/java/dev/mineport/launcher/ui/mods/ModsDialog.kt');
must('模组能禁用', modsDialog, /DISABLED_SUFFIX/, '改名而不是移走，用户自己也能看懂');
const contentInstaller2 = read('app/src/main/java/dev/mineport/launcher/mod/ContentInstaller.kt');
must('禁用的不算已装', contentInstaller2, /!isDisabled\(it\.name\)/, '下载页要重新出现安装按钮');
must('读 depends 只取 key', modCompat2, /fun readFabricDepends/, '前置装没装，先不管版本约束');
must('依赖体检在', instanceHealth, /depsItem\(filesDir, instance\)/, '缺前置的表现完全指不到"少装了一个"');
must('内置依赖不算缺', instanceHealth, /BUILTIN_DEPENDS/, 'minecraft/fabricloader 由加载器提供');
must('返回键不直接杀进程', gameActivity, /onBackPressedDispatcher\.addCallback/, 'MC 退出要存世界，杀进程会丢进度');
must('返回键转 Esc', gameActivity, /GLFW_KEY_ESCAPE, NativeRenderer\.KEY_PRESS/, '让游戏自己弹暂停菜单');
must('Esc 常量对得上', gameActivity, /private const val GLFW_KEY_ESCAPE = 256/, 'GLFW 的 Esc 就是 256');

let failed = 0;
for (const check of checks) {
  if (!check.ok) failed += 1;
  console.log(`${check.ok ? 'PASS' : 'FAIL'}  ${check.name}${check.ok ? '' : `  ← ${check.detail}`}`);
}
console.log(`\n${checks.length - failed}/${checks.length} passed`);
process.exit(failed === 0 ? 0 : 1);