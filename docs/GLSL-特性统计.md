# GLSL 特性统计（第二阶段转译器的工作量基线）

> 目的：在动手写「GLSL 转译器」之前，先量清楚**主流光影包到底用了哪些 GL 特性**，
> 避免按「GLSL 330 → 320」的想当然去设计。结论会直接改变转译器的优先级。

- 统计时间：2026-11-29
- 脚本：`build/glsl_scan.py`（只读 zip 里的 `.vsh/.fsh/.gsh/.glsl/.comp`，正则计数）
- 包来源：Modrinth 最新版（下载到 `build/shaderpacks/`）

| 包 | 体积 | 文件数 |
|---|---|---|
| BSL Shaders | 1107 KB | 274 |
| Complementary Reimagined | 554 KB | 415 |
| Complementary Unbound | 554 KB | 415 |
| Sildur's Vibrant Shaders (Extreme) | 245 KB | 129 |
| Photon Shader | 3766 KB | 575 |

## 一、统计结果

| 包 | 文件 | `#version` 分布 | `layout(binding)` | `layout(location)` | `gl_FragColor` | `gl_FragData` | `texture2D()` | `highp` | uniform 数组 | `#include` | 导数函数 | SSBO/image | 几何着色器 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| bsl-shaders | 274 | v120:179, v130:3 | 0 | 6 | 1 | **117** | **179** | 0 | 0 | 571 | 22 | 5 | 0 |
| complementary-reimagined | 415 | v130:213, v400:3 | 0 | 3 | 0 | **74** | **122** | 0 | 0 | 844 | 25 | 11 | 0 |
| complementary-unbound | 415 | v130:213, v400:3 | 0 | 3 | 0 | **74** | **122** | 0 | 0 | 844 | 25 | 11 | 0 |
| sildurs-vibrant-shaders | 129 | v120:108 | 0 | 9 | 3 | **117** | **414** | 0 | 0 | 114 | 6 | 0 | 0 |
| photon-shader | 575 | v400:389, v430:12, v410:3 | 0 | 51 | 0 | 0 | 1 | 0 | 0 | 889 | 20 | 3 | 0 |

（`导数函数` = `dFdx`/`dFdy`/`fwidth`；`SSBO/image` = `buffer {}` + `imageLoad/imageStore`）

## 二、关键发现

### 1. 没有一个包用 GLSL 330

实际版本是 **120 / 130 / 400** 三档：

- **BSL、Sildur's** → GLSL 120（最老的一代，`attribute`/`varying`/`texture2D`/`gl_FragData`）
- **Complementary（Reimagined & Unbound 同源）** → GLSL 130
- **Photon** → GLSL 400（还有 12 个 430、3 个 410）

> 这推翻了「直通层提供 GL 3.3 → 着色器自然就是 330」的假设。**转译器的真正输入是 120/130**，
> 而这两代与 GLES 3.2 的差距比 330 大得多。

### 2. 最大的两个硬伤：`gl_FragData` 与 `texture2D`

- `gl_FragData[N]`：**GLES 完全没有**这个内建（ES 没有 legacy 兼容层）。所有 MRT（多渲染目标）
  的 deferred 管线都靠它写 G-buffer。必须改写成 `layout(location = N) out vec4 fragDataN;` 并做
  **全局符号替换 + 声明注入**。
- `texture2D()`：ES 3.2 只有 `texture()`。虽然可以机械替换，但要处理 `texture2D` 作为宏/函数指针
  的少见写法（统计里未见，但 Iris 的 include 展开后可能出现）。

### 3. 精度限定符一个大坑

`highp` 出现 **0 次** —— 说明这些包完全依赖桌面 GL 的默认精度（`highp` for float）。
GLES 的 fragment shader 默认是 **`mediump`**，直接跑会导致：

- 光照计算精度不足（条带、色块）
- 深度重建（`gl_FragCoord.z` 反算）误差放大到可见

→ 转译器**必须给每个 fragment shader 注入 `precision highp float;`**（以及 `highp sampler2D`）。

### 4. 好消息：三件事不是障碍

- `layout(binding)` **0 次** → 所有 uniform block 都靠 `glUniformBlockBinding` 显式绑定，
  ES 3.2 的 `glUniformBlockBinding` 语义一致，**不用重写声明**。
- uniform 数组 **0 次** → 不用处理数组步长/打包差异。
- 几何着色器 **0 个** → ES 不支持几何着色器这件事，**五个主流包都不受影响**。
- SSBO/image 只有 3–11 处 → 是 Photon/Complementary 的可选特性（云、后处理），
  不做也能跑，做了更好。

### 5. `#include` 必须自己做

571–889 次 `#include`，这是 **Iris 的 shader 预处理语法**（不是 GLSL 标准）。
转译器第一条流水线就是 **include 展开**（`#include "/path/file.glsl"` → 递归内联），
然后才能谈语法转换。

## 三、对转译器设计的影响

| 阶段 | 工作 | 依据 |
|---|---|---|
| P0 | include 展开器（递归 + 去重 + 循环检测） | 571–889 次 `#include` |
| P1 | `#version` 重写 + `attribute/varying → in/out` | 120/130 全量 |
| P2 | `texture2D/textureCube → texture` | 179/122/414 次 |
| P3 | `gl_FragData[N] → layout(location=N) out` | 117/74/117 次 |
| P4 | 注入 `precision highp float;` + `highp sampler2D` | `highp` 0 次 |
| P5 | 可选：SSBO/image 映射（Photon 云层、Complementary 后处理） | 3–11 处 |
| — | **不需要**：几何着色器、UBO 声明重写、uniform 数组 | 统计为 0 |

**工作量判断**：P0–P4 是「文本级 + 少量语义」的活，不涉及 IR，也不涉及反射。
按一个人写，P0–P2 约 2–3 天，P3–P4 约 1–2 天，P5 视需求。

> 这与「GLSL 330 → 320 的少量删减」是**完全不同的量级**——之前的估算偏乐观。
> 但好消息是这些转换都是**确定性的字符串/语法变换**，不需要理解光影语义。

## 四、待办

1. P0 include 展开器原型（离线可写，用这五个包做回归）
2. 把统计脚本升格成 `scripts/glsl-scan.py`（可复跑）
3. 第二阶段开工前，再补两个样本：Photon 的 `clouds` 目录、Iris 自带的内置 shader（验证极端语法）
