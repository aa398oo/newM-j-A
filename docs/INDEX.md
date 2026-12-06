# 文档索引

> 读文档从这一页开始。**只有两份是权威**：`项目纲领.md`（做什么、做到哪）与 `决策台账.md`（为什么这么定）。
> 其余都是专题资料或历史存档，互相冲突时以这两份为准。

## 权威（先读这三份）

| 文档 | 用途 |
|---|---|
| [项目纲领.md](项目纲领.md) | 五个里程碑（每个都有「手机上能看见什么」的验收）+ 明确不做 + 节奏约定 |
| [决策台账.md](决策台账.md) | D91–D171 决策记录，每条都写「为什么」和「代价」 |
| [HANDOFF.md](HANDOFF.md) | 当前进度快照、最近提交、下一步做什么 |

## 现状与验证

| 文档 | 用途 |
|---|---|
| [VERIFY.md](VERIFY.md) | 构建与运行验证方法 |
| [VERIFY-TOUCH.md](VERIFY-TOUCH.md) | 局内触控验收 |
| [真机回归-清单.md](真机回归-清单.md) | 手机回到手上后的逐项验收单（六节，含失败时抓什么） |

## 技术与专题

| 文档 | 用途 |
|---|---|
| [技术说明书.md](技术说明书.md) | **全项目明细与原理**：分层架构、启动链路、自研直通层/输入层/FPS/测试后台、已知死路、文件索引、术语表 |
| [高帧率-自研方案.md](高帧率-自研方案.md) | 七个不碰生态的提速方案：剖析器 / 状态去重 / 程序二进制缓存 / 线程调度 / 动态分辨率 / 纹理上传 / 直通层 P1 |
| [路线C-GL33直通层.md](路线C-GL33直通层.md) | 直通层技术方案、GL 3.3→GLES 3.2 差异清单（**当前暂停**，见纲领） |
| [性能-优化路线.md](性能-优化路线.md) | 渲染栈现状、转译开销三来源、P0–P3 排期 |
| [Forge-后置备忘.md](Forge-后置备忘.md) | M5 时怎么做 Forge：官方 installer + 模块层六条死路 |
| [战略-研发路线图.md](战略-研发路线图.md) | 早期三阶段路线与你当时的原话（**已被纲领取代**，仅存历史） |
| [参考资料.md](参考资料.md) | 本地已下的源码与规范（Sodium / Iris / Pojav + GL·GLES spec）、在线链接、按问题查表 |

## 设计与协作

| 文档 | 用途 |
|---|---|
| [设计/UX-BACKLOG.md](设计/UX-BACKLOG.md) | UX-14~22 设计定案 |
| [设计/UX-22-动画系统.md](设计/UX-22-动画系统.md) | 命令方块/图标动画规格（T1–T6） |
| [设计/BRAND.md](设计/BRAND.md) · [设计/DESIGN-STYLE.md](设计/DESIGN-STYLE.md) | 品牌与视觉规范 |
| [../teaser/](../teaser/) | 安卓版「超 · 先行预告」：`teaser.mp4` 成片（18s/1080p）+ `render_teaser.py` 渲染脚本 + `make_audio.py` 音轨脚本 |
| [../teaser/](../teaser/) | 「超 · 先行预告 II」：`teaser2.mp4` 成片（24s/1080p，简洁/流畅/兼容/个性四主题，无实机画面）+ `render_teaser2.py` + `make_audio2.py` |
| [../teaser/](../teaser/) | 「超 · 先行预告 II · 界面演示版」：`teaser3.mp4` 成片（24s/1080p，四段都配真机截图，带设备外框与章节进度）+ `render_teaser3.py` + `make_audio3.py` |
| [../teaser/](../teaser/) | 「超 · 先行预告 II · 全代码界面动画版」：`teaser4.mp4` 成片（27s/1080p，首页/下载页/个性化页全部由 Pillow 逐帧绘制，tab 滑动、列表滚动、主题色整屏切换）+ `render_teaser4.py` + `make_audio4.py` |
| [../teaser/launcher-walkthrough/](../teaser/launcher-walkthrough/) |
| [../teaser/magnetic-launch/](../teaser/magnetic-launch/) | **「磁贴聚合」14s 产品短片**：`teaser/magnetic.mp4` 成片（14s/1080p，空白虚空→磁贴浮现漂浮→引力聚拢拼成启动器界面→发光圆点三次轻点切换三页→戛然而止→Logo+「自研直通层」「游戏无比丝滑」定格，一镜到底无硬切）+ HyperFrames 工程 + `make_audio7.py` | **「启动器交互演示」**：`teaser/walkthrough.mp4` 成片（40s/1080p，桌面点开→首页选版本→启动加载→游戏摇杆→下载页滚动→详情安装→个性化换蓝→收尾，全程 CSS 复刻 UI + 光标交互）+ HyperFrames 工程 + `make_audio6.py` |
| [../teaser/passthrough/](../teaser/passthrough/) | **「直通层」核心卖点片**：`teaser/passthrough.mp4` 成片（26s/1080p，GL3.3→GLES3.2 直通层，12 个调用被压橙 / 光束绕开 / 双轨脉冲 / 六层深度板 / shader 330→320es / multi-draw 拼合 / 手机进世界）+ HyperFrames 工程（`index.html`/`styles.css`/`scenes.js`）+ `make_audio5.py` |
| [AI-COLLAB.md](AI-COLLAB.md) | 与外部 AI（豆包）协作的提问模板 |
| [豆包/](豆包/) | 历次豆包问答存档（8 份） |

## 归档（只读，不再维护）

[archive/](archive/) —— 含 `BUILD-STATUS.md`（11-22 旧进度存档）、`GLSL-特性统计.md`（光影方向已否决，数据留作资料）、两份 Forge 求助、FCL 参考资料、旧体检报告。

## 维护约定

1. 每完成一个里程碑 → 更新 `项目纲领.md` 与 `HANDOFF.md`
2. 每个技术决定 → 追加一条 `决策台账.md` 的 D 编号（**编号唯一，不重复**；写「为什么」和「代价」，不写流水账）
3. 新增文档前先问「它会替代哪一份」——能合并就合并，不要让同一件事有两份说法
4. 台账超过 200KB 时按里程碑拆分（D1–D90 归档）
