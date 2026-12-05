# 直通层 · 核心卖点预告片（HyperFrames 工程）

第四支先行预告，主题从「界面」转向**核心卖点：自研直通层**（GL 3.3 → GLES 3.2 零翻译）。
不再是逐帧 Python 渲染，而是可编辑的 HTML composition：GSAP 时间线 + CSS 布局，用 HyperFrames 0.9.7 出片。

- 时长 26s / 1920×1080 / 30fps
- 成片：`teaser/passthrough.mp4`（入库版，压到 push 上限内）
- 母版：`renders/passthrough_v1.mp4`（本机，不入库）

## 目录

```
passthrough/
  index.html          # 根 composition（data-composition-id="main"，26s）
  styles.css          # 视觉：暗色 + 青绿强调色，等宽字体做技术标注
  scenes.js           # GSAP 绝对时间线（window.__timelines['main']）
  vendor/gsap.min.js  # GSAP 3.15.0 本地副本，避开 CDN
  assets/fonts/       # msyh.ttc / msyhbd.ttc / consola.ttf（36MB，不入库）
  hyperframes.json    # 项目元数据
```

字体来源：`C:\Windows\Fonts\msyh.ttc`、`msyhbd.ttc`、`consola.ttf`，拷到 `assets/fonts/` 即可（结构重演时手动补）。

## 分镜

| 时间 | 段落 | 内容 |
| --- | --- | --- |
| 0–2.6s | A 开场 | 「直通层」逐字升起 + 同心圆环 + 副标「Mineport 自研 · GL 3.3 → ES 3.2」 |
| 2.6–7.0s | B 问题 | 12 个高清调用方块自右向左穿过 x=940 的窄口，被压成橙色碎片；三根汇聚线 + GL4ES 标注 |
| 7–9.0s | C 转折 | 一束光横向展开、上下分离出暗缝，竖切面闪一下；「所以我们绕开了它」 |
| 9–11.8s | D1 直通 | GL 3.3 / GLES 3.2 双轨同步脉冲（1:1 映射） |
| 11.9–14.8s | D2 深度 | 6 层 DEPTH 半透明板错位堆叠（FBO 直接透传） |
| 14.8–17.5s | D3 着色器 | `#version 330 core` 划掉 → `#version 320 es`；6 块地形从散乱飞入拼合（multi-draw） |
| 17.5–22.5s | E 结果 | 手机升起，屏幕里 60 FPS + Loading 58 mods + Sodium/Fabric API |
| 22.5–26s | F 收尾 | LOGO 扫光 + Mineport + 仓库地址 |

## 渲染

前置：Node、Edge（或 Chrome）、ffmpeg。本机用 PC 工程的 ffmpeg（只读调用，不改 PC 目录）：

```powershell
$env:PATH = 'C:\Users\as150\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin;' +
  'C:\Users\as150\Downloads\适配项目\windows-launcher-plan\teaser\node_modules\.pnpm\@ffmpeg-installer+win32-x64@4.1.0\node_modules\@ffmpeg-installer\win32-x64;' + $env:PATH
$env:HYPERFRAMES_BROWSER_PATH = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
$hf = 'C:\Users\as150\AppData\Local\openmotion\apps\0.2.1-cb890dd00f9de235\node_modules\.bin\hyperframes.cmd'

Push-Location X:\android\teaser\passthrough
& $hf lint
& $hf snapshot --at 1.5,5.2,8.6,13.8,16.9,20.4,24.6   # 出 PNG 校对
& $hf render . -o renders/passthrough_v1.mp4 -f 30 -q looks
Pop-Location
```

校验单帧用 `.hyperframes/artifacts/snapshots/<uuid>/contact-sheet-*.jpg` 或直接看 `frame-XX-at-Xs.png`。

## 成片

`renders/passthrough_v1.mp4`（CRF 16，3,639,032 字节）→ 加 `teaser/audio5.wav` 再压一道：

```powershell
& $ff -y -i renders/passthrough_v1.mp4 -i ../audio5.wav -c:v libx264 -preset slow -crf 28 `
  -pix_fmt yuv420p -profile:v high -c:a aac -b:a 64k -shortest -movflags +faststart ../passthrough.mp4
```

→ `teaser/passthrough.mp4` **1,149,039 字节**，26.000s，1920×1080/30fps，视频 280 kb/s + 音频 65 kb/s。
260s 的暗色渐变片在 350 kb/s 下没有明显色带，仍能压住 push 的 1.4MB 门槛。

## 调试记录（踩过的坑）

1. **HUD 与场景小标重叠**：`.hud-left`（left 160 / top 66）和 `.sc-head`（left 160 / top 66）叠在一起，截图显示「MINEPORT 问题 一 问题」。把 `.sc-head` 下移到 `top: 112px`，标签改英文（TRANSLATOR / PASSTHROUGH / RESULT）避免与 HUD 章节重复。
2. **HUD 章节文字重影**：`scenes.js` 往 `#hud-chapter` 里 append 5 个 `<span>`，而 HTML 里原有的「直通层」文本没清，两者叠在 `left: 0`。改成先 `textContent = ''` 再插入。
3. **深度层堆不能用 3D 透视**：`rotateX(56deg) + translateZ(34px)` 在 2D 截图里塌成一条斜板。改成 2D 阶梯：每层 `translateY(-i*50px) scale(1-i*0.045) rotate(-7deg)`，层标签放左下角（底部 50px 是露出区，不会被上层盖住）。
4. **C 段光束 1px 看不见**：`.c-beam` 高度 1px 在 1080p 只剩一条细纹。改 3px + `box-shadow` 光晕，上下分离距离 ±96px 才看得出「切开」。
5. **磁盘空间**：HyperFrames 渲染中间帧放 `%TEMP%`，C 盘只剩 0.3GB 时直接报 `Low disk space` 并退出。渲染前清 `C:\Users\as150\AppData\Local\Temp` 与 `app/build`，留 ≥3GB。
6. **字体**：`body` 只写 `'MineSans', sans-serif`；写 `'Microsoft YaHei'` 会触发 lint 的 `font_family_without_font_face`（系统字体没有 @font-face）。
7. **ffprobe 缺失会让渲染直接退出**：`hyperframes render` 的前置自检里 `checkFFprobe` 是 hard error（`✗ FFprobe not found` → 退出码 1），而 PC 的 `@ffmpeg-installer` 只有 `ffmpeg.exe`。从 npm 取 `@ffprobe-installer/win32-x64@5.1.0` 的 tarball（27.4MB，网络慢，curl 断点重试约 20 分钟），`tar -xzf` 得 `package/ffprobe.exe`（80,995,328 字节，gyan.dev essentials 2023-02-13 构建），渲染前设 `$env:HYPERFRAMES_FFPROBE_PATH` 指向它即可（也可丢到 `<项目>/.hyperframes/bin/ffprobe.exe`，CLI 会自己找）。**半截 tarball 也能解出一个同尺寸的 exe，但运行报 0xC0000005，必须校验 curl 100%。**
8. **配乐是脚本产物**：`teaser/make_audio5.py` 用 numpy 合成 26s，跟着分镜走（B 段机械 tick 越走越密、C 段 impact、D1 双轨脉冲、D2 六层 bell、D3 六块落位 bass、E 段琶音、F 段长尾）。产物 `teaser/audio5.wav` 4.99MB 不入库。
9. **lint 的 nested_structure 警告**：section 里含子元素会建议拆 sub-composition；本片 6 个 section 都这样，但渲染按 clip 的 data-start 正常切换，暂不阻塞。

## 与前三支的关系

teaser1/2 是抽象四主题，teaser3/4 是界面演示；这支第一次讲**技术卖点**，素材全部来自直通层的真机结论（D174/D176/D177/D178：KHR_debug、深度纹理、glMapBuffer、PROXY_TEXTURE、shader 330→320 es、multi-draw 循环展开、Sodium 0.5.7 进世界）。
