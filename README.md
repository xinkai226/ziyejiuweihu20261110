# 链接伙伴 · Linked Companions

> 与狐、狼等伙伴建立链接，可进入合体状态并肩作战的 Minecraft 生存向模组。
> Minecraft 1.20.1 · Forge 47.x / Fabric · 客户端与服务端均需安装
---

## 目录

- [这是什么](#这是什么)
- [特色一览](#特色一览)
- [玩法详解](#玩法详解)
- [按键](#按键)
- [面板页签](#面板页签)
- [安装](#安装)
- [指令速查](#指令速查)
- [可选搭配与兼容](#可选搭配与兼容)
- [配置文件](#配置文件)
- [从源码构建](#从源码构建)
- [Forge 与 Fabric 的差异](#forge-与-fabric-的差异)
- [排障](#排障)
- [版本状态](#版本状态)
- [已知限制](#已知限制)
- [使用范围](#使用范围)
- [许可与致谢](#许可与致谢)

---

## 这是什么

《链接伙伴》是一款围绕"人与伙伴链接"的生存向模组。

玩家与伙伴建立链接后，可以进入**合体态**：玩家自己保留操作，伙伴以独立模型贴身作战，双方共享一套技能与加成。伙伴会替玩家承受致命伤，倒下后进入复活倒计时；玩家自身再受致命伤则进入倒地流程，可等待队友救援或放弃重生。

模组不是"加一只宠物"那么简单，它自带一整套玩法骨架：

- 独立于原版护甲的**护甲板**体系
- 一个可反复刷新的**辐射维度**与四段辐射状态机
- 四类**话机任务**，带队伍共享与投票取消
- **金币经济**与两套货架
- **铭刻**成长、状态栏改造、自绘聊天面板与音乐播放器
- 与枪械、地图、玩家模型、恐怖类模组的对接层

目前有两位可链接的伙伴：**九尾狐**与**霜风狼**，技能、模型、站位逻辑各自独立，可随时切换上场。

---

## 特色一览

| 模块 | 一句话 |
|---|---|
| 链接 / 合体 | 一键切换合体态，四类技能、独立模型、共享加成 |
| 挡刀与倒地 | 伙伴替死 → 伙伴读秒；玩家再死 → 倒地等待救援 |
| 护甲板 | 450 点，与血量分开结算，破碎有音效与恢复规则 |
| 辐射区 | 独立维度、街区轮换、四段状态机、撤离点、双倍赏金 |
| 任务链 | 占领 / 狩猎 / 运输 / 破坏，队伍共享进度，60% 投票取消 |
| 队伍 | 上限可配、建队即关友伤、掉线移出、队长自动移交 |
| 经济 | 击杀按血量结算、命中给钱；两套货架按物品 ID 定价 |
| 铭刻 | 12 个等级、2 列 7 行面板、状态栏 6 格 + 折叠位 |
| 恐怖兼容 | 内置恐怖生物清单、行为学习、业力字段与黑幕对接 |
| 枪械 | TaCZ 弹匣按物品隔离、枪械升级可伤特殊怪、爆炸弹药 |
| 聊天 / 音乐 | 自绘聊天面板、电台 / 本地 / 网易云三音源 |

---

## 玩法详解

### 1. 链接与合体

按 **J** 建立或解除链接。合体态下伙伴的模型贴在玩家身上，玩家操作不变，技能、护甲板、被动同时生效。

技能共 6 条池子，按住面板「技能」页切换装备，**不额外占用按键**：

| 形态 | 技能池 |
|---|---|
| 冰形态 | 吟唱 / 暴风雪 / 冰锥 / 暴风雪·域（冷却 60 秒，半径 110，持续 35 秒） |
| 紫夜 | 吟唱 / 冰锥 / 雷击 / 雷爆区（冷却 90 秒，半径 110，持续 30 秒） |
| 霜风狼 | 冰刃 / 尾扫 / 旋刃风暴 / 霜狼召唤 / 究极（天降巨狼） |

技能激活不用指令：面板技能页**长按 2 秒**且等级达到 100 才算装上，松手作废（服务端计 40 tick 防误触）。

### 2. 伙伴：挡刀、倒地、复活读秒

- 合体态受致命伤时，**先判伙伴替死**，再判玩家倒地；解合不走"还原链接前血量"，而是直接回满并短窗口校正。
- 伙伴倒下后进入复活读秒，两只伙伴共用同一套读秒逻辑；玩家原版重生后伙伴会跟着补回。
- 玩家真死时，上场伙伴一起倒下走正常读秒，**不会**被简单收起。
- 宠物停放：伙伴死亡即收、旁观者视角自动收起；重进世界按 UUID 与存档快照重建，不会变成多只。
- 宠物态可右键自己的霜风狼上背（单人座），合体态只有本队成员能骑。

### 3. 护甲板

- 上限 **450 点**，优先于血量吸收伤害，与血量分开结算。
- 破碎有独立音效；破碎后按等级恢复，脱战后渐变回血。
- 重生后 HUD 走三次补推，避免出现"护甲 0/450"的假显示。
- 日志关键字 `[护甲] 重生补推`、`[护甲自检]` 可用于排查"掉血但护甲没动"。

### 4. 辐射区（`/Linked Companions rad`）

一个独立维度，落点是随机街道上空 Y464 跳伞，自动开伞。

**四段状态机**

| 阶段 | 时长 | 说明 |
|---|---|---|
| 静默 | 0~30 分（随机） | 安全，可正常搜刮 |
| 辐射扩散 | 15 分 | 半径 R50 → 560 推进 |
| 全图辐射 | 10 分 | 撤离点关闭 |
| 消退 | 10 分 | 撤离点整批换位 |

**侵蚀顺序**：头盔防毒时长 → 防护池（上限 300 秒）→ 护甲 −5/秒 → 生命 −2/秒。

**其他规则**

- 撤离点：绿点保底 4 个；扩散到全图期间关闭；消退期换位。按 **F** 且准星对准才能走。
- 赏金：辐射维度内击杀按原值 **×2**。
- 进场闸门：单人右键紫信标或准星对准按 F，10 秒倒计时；组队需 30 秒内全员确认，超时或任一人取消即作废。
- `/Linked Companions rad newmap` 可作废当前地图、轮次 +1，下次进场是全新街区。

### 5. 任务链（`/Linked Companions quest`）

四类话机任务：**据点（capture）/ 猎杀（hunt）/ 运输（deliver）/ 破坏（sabotage）**，另有一条红衣学姐任务。

- 破坏任务需要在三个点同时点燃 C4。
- 队伍内进度共享。
- 取消走投票：单人直接撤；组队需 **60%** 同意（2 人=2/2、3 人=2/3、4 人=3/4）；已投过再点等于撤销。
- 任务卡出现在三处：右上角 HUD、打开背包时左侧、行囊面板内嵌（仅 Forge）。

### 6. 队伍（`/Linked Companions squad`）

- 上限默认 4，可用 `/Linked Companions squad max <1-64>` 改（写 `config/Linked Companions-squad-max.txt`）。
- 落地为原版计分板队伍，名字 `jw_<队长名>`，重启仍在。
- **建队即关友伤**，模组所有伤害路径都会被挡，外层还有四道兜底。
- 队员掉线 30 秒提醒、60 秒移出；队长掉线或退队自动移交在线队员。
- 只剩一人不自动解散（仅隐藏显示）。

### 7. 经济与商店

- 击杀按血量结算、命中给金币；`/Linked Companions money` 查看。
- 两套货架，不走指令、直接点按钮：

| 货架 | 商品 |
|---|---|
| 补给兵（辐射维度） | 免费补满防护池（60 秒冷却）+ 补弹；普通头盔 4500 / 高级 8000 / 抗辐射药 ×4 4000 |
| 九尾狐（Shift+右键自己的伙伴） | 普通头盔 5000 / 高级 15000 / 抗辐射药 ×3 3000 / 补满防辐射 1500（40 秒冷却） |

- 面板商店底部有「☢ 辐射补给」子页和附魔书页：防毒 I~IV 3000 / 6000 / 10000 / 15000，防毒修复 I/II 5000 / 8000。
- 宠物态补给捷径：准星对着或 4 格内的自家霜风狼（同队队友的也算）单击 F。

### 8. 铭刻与状态显示

- 铭刻共 12 个等级，面板「铭刻」页 2 列 × 7 行，顶部显示「铭刻 N/13」。
- 常驻状态栏：正方形格子（20 GUI 像素），一行 6 格、最多 6 行，超出折成「+N」。
- 背包详情栏：贴背包面板右缘 122 宽，每行「图标 + 名字 + 秒数 / 常驻 / Lv」。
- 没触发的状态不显示；原版「图标 + 名字 + 时长」长条已被真屏蔽。
- 打开任何界面时，聊天与音乐面板不绘制。

### 9. 恐怖生物管理

- `/Linked Companions horror` 系列指令：列出、扫描附近 32 格、查看行为学习清单、按半径清除、重读名单、按 modid 追加。
- 内置清单含 ARACHNID 2.0（含泰坦巨蟒）、Ophidiophobia（蛇灾全套），并过滤非怪实体。
- 陌生怪打了你一下，伙伴会自己"学会"它，写进行为学习清单。

### 10. 枪械与投射物

- 与 TaCZ 对接：弹匣按物品隔离，枪械升级后可伤害特殊怪，狙击枪可带爆炸弹药附魔。
- 桃木剑、符纸、桃木板为一套独立的近战/道具线。
- 友伤拦截覆盖四个入口：看门狗补伤、三击必杀、爆炸弹药、枪械特殊伤害，友方一律跳过。

### 11. 聊天面板与音乐

- 按 **T** 打开自绘聊天面板：回车发送、Tab 补全/切频道、Esc 关闭、↑↓ 滚历史。
- 常驻只读条显示最新 2 行 + 播放条。
- 三音源：本地目录、电台、网易云（需要粘贴网页 Cookie）。
- `/Linked Companions music panel corner` 可把面板停靠到右中 / 左下 / 右下 / 左上。

### 12. 移动与部署

- 滑铲（C）、跳伞（双击空格开伞，再按收伞）。
- 复活部署三档：原版（死亡点/床）、空投（离地降落 + 降落伞）、自动（仅自制辐射维度走空投）。
- 出生方式二选一：村庄 / 原生点。
- 开局补给：随机枪 + 一组弹药 + 6 块护甲板 + 近战，另补一枚九尾蛋。

---

## 按键

默认值，可在「控制 → 按键绑定 → 九尾」修改。

| 键 | 作用 |
|---|---|
| J | 链接 / 解除链接（合体） |
| Q | 冰系技能（池内第 1 槽，合体态才放） |
| E | 形态技能（池内第 2 槽，合体态才放） |
| X | 重击 / 大招（随时可放） |
| K | 大招轮盘 |
| F | 九尾面板；准星对准时兼撤离点 / 信标进场 / 宠物补给 / 拾取 |
| C | 滑铲 |
| U | 连杀装载（Killstreaks，Forge） |
| ALT | 战术轮盘：上=邀请入队，左下=离开队伍，右下=标注敌人（Forge） |
| 空格 | 跳伞：双击开伞、再按收伞 |
| T | 聊天（自绘面板） |
| Shift + 右键 | 自己已驯服的九尾狐 = 货架 |

---

## 面板页签

按 **F** 打开。

- **Forge（10 页）**：行囊 / 装扮 / 武器 / 商店 / 技能 / 铭刻 / AI 对话 / 连杀 / 队伍 / 优化
- **Fabric（8 页）**：行囊 / 装扮 / 武器 / 商店 / 技能 / 铭刻 / AI 对话 / 优化

「装扮」页是简介 + 被动滚动，顶部可切换上场伙伴；「武器」页分锻造（原版铁砧那套）与升级（铁片 + 铁锭或九尾材料换 +1 级）两个子页。

---

## 安装

**Minecraft 1.20.1**

### Forge 47.x

1. 安装 Forge 47.x 客户端与服务端
2. `Linked Companions-0.6.67.jar` 放入 `mods/`
3. **本版未内嵌前置，需另装** `geckolib-forge-1.20.1-4.8.6.jar`（GeckoLib 4.8.6，必须是 4.x）

### Fabric

1. 安装 Fabric Loader 0.15.x + Fabric API
2. `Linked Companions-fabric-0.6.67.jar` 放入 `mods/`
3. 若启动提示缺少 GeckoLib，补装对应 loader 的 GeckoLib 4.8.6

> 前置缺失时游戏会在启动阶段直接报错退出，不会进到主菜单。
> 单人存档、局域网、专用服务器都建议两端都装，本模组含服务端逻辑（实体、同步、任务、辐射维度）。

---

## 指令速查

完整指令表共二十三节，见仓库内的《指令说明》文档。这里列常用的。

### 伙伴与技能

| 指令 | 作用 |
|---|---|
| `/Linked Companions link` | 建立 / 解除链接（同 J） |
| `/Linked Companions pet fox\|wolf\|status` | 切换上场伙伴 / 查看两只状态 |
| `/Linked Companions wolf spawn\|link\|status` | 召唤霜风狼、开关合体态、查看状态（Forge） |
| `/Linked Companions wolf cast blade\|tail\|tornado\|summon\|ult` | 技能直放（验收用通道） |
| `/Linked Companions charge [all\|q\|e\|x\|0\|1\|3]` | 技能充满（OP） |
| `/Linked Companions skill grant\|reset <玩家> <技能ID>` | 技能激活 / 清除（OP） |
| `/Linked Companions downed` | 直接进入倒地状态（测试救援流程） |

### 辐射区

| 指令 | 作用 |
|---|---|
| `/Linked Companions rad` | 进辐射区（在里面时回中心） |
| `/Linked Companions rad leave` | 退出辐射区回主世界 |
| `/Linked Companions rad newmap` | 换下一轮街区（OP） |
| `/Linked Companions radstatus` | 自查维度 / 池 / 头盔 / 阶段 |
| `/Linked Companions radenter yes\|no` | 紫信标全员进场确认 / 取消 |
| `/Linked Companions radshop helmet\|pill` | 补给兵货架 |

### 任务与队伍

| 指令 | 作用 |
|---|---|
| `/Linked Companions quest` | 查看四条任务各自状态 |
| `/Linked Companions quest capture\|hunt\|deliver\|sabotage` | 开局一条任务（OP） |
| `/Linked Companions quest cancel` / `vote` | 发起取消 / 投同意票 |
| `/Linked Companions squad max <1-64>` | 队伍上限（OP） |
| `/Linked Companions squad invite <玩家>` | 邀请附近玩家（Fabric 独有） |
| `/Linked Companions squad kick <玩家>` / `leave` | 踢人 / 退队 |

### 经济与补给

| 指令 | 作用 |
|---|---|
| `/Linked Companions money` | 查看金币 |
| `/Linked Companions money add\|set\|take <数>` / `give <玩家> <数>` | 加 / 设 / 扣 / 转账（OP） |
| `/Linked Companions starter` | 重发开局补给 + 补一枚九尾蛋 |
| `/Linked Companions supply` | 召唤行商补给 |
| `/Linked Companions anvil` | 脚下放九尾锻造台 |
| `/Linked Companions deploy [vanilla\|airdrop\|auto]` | 复活部署方式 |
| `/Linked Companions spawn [village\|default]` | 出生方式 |

### 规则与联动

| 指令 | 作用 |
|---|---|
| `/Linked Companions pvp [on\|off\|reset\|query]` | PVP 总开关（OP），改完立即生效 |
| `/Linked Companions chat [chatty\|normal\|quiet\|off\|status]` | 话痨档位 |
| `/Linked Companions horror list\|scan\|learned\|purge\|reload\|add` | 恐怖生物管理 |
| `/Linked Companions compat status\|autotune\|streak` | 连杀兼容（装了 Killstreaks 才有效，Forge） |
| `/Linked Companions ysm [push <模型ID>]` / `ysm upload on\|off` | YSM 模型临时共享与上传闸门（Forge） |
| `/Linked Companions ai status\|on\|off\|url\|key\|model\|prompt\|test` | AI 台词接口 |
| `/Linked Companions marks [on\|off\|debug]` | 单位框选标注（客户端） |
| `/Linked Companions map label\|scale\|reload` | 旅行地图标签（客户端，Forge） |
| `/Linked Companions music ...` | 聊天面板 / 音乐播放器（客户端） |

---

## 可选搭配与兼容

| 模组 | 关系 | 说明 |
|---|---|---|
| GeckoLib 4.8.6 | **前置** | 模型与动画库；本版需手动安装 |
| TaCZ · 永恒枪械工坊：零 | 联动 | 枪械、弹药、弹匣隔离、枪械升级 |
| JourneyMap | 联动 | 地图标签样式、图标、伙伴位置 |
| YSM · 是，史蒂夫模型 | 联动 | 合体态临时收起玩家皮肤（`/Linked Companions ysm push`） |
| Killstreaks | 联动 | 连杀播报与奖励节奏，`/Linked Companions compat` 自动优化配置 |

以下只在玩法层面推荐，**没有代码对接**，装不装都不影响本模组运行：

The God（业力字段对接除外）、雾中人、危言耸听（Alarmist）、不是我的狗（重写版）、哭泣天使、失落城市。

---

## 配置文件

放在 `config/` 下，改完多数 5 秒内生效或重启生效。

| 文件 | 用途 |
|---|---|
| `Linked Companions-squad.txt` | 队伍白名单，一行一个玩家名 |
| `Linked Companions-squad-max.txt` | 队伍人数上限 |
| `Linked Companions-gun-drop.txt` | 枪械掉落概率 |
| `Linked Companions-streak-slots.txt` | 连杀奖励槽位（Forge） |
| `Linked Companions-horror.txt` / `Linked Companions-horror-learned.txt` | 恐怖生物额外名单 / 行为学习清单（自动写） |
| `Linked Companions-ai.properties` | AI 台词接口 |
| `Linked Companions-chat.properties` | 话痨档位 |
| `Linked Companions-evac.properties` | 紧急撤离设置 |
| `Linked Companions-memory.txt` | 内存优化 |
| `Linked Companions/music.json`、`Linked Companions/radio-bad.txt`、`Linked Companions/music/` | 音源、坏台名单、本地音乐目录 |
| `yes_steve_model/custom/`、`auth/`、`Linked Companions_share/` | YSM 本地模型 / 服务端接管 / 共享标记 |

客户端显示相关（Forge 走 `Linked Companions-client.toml`）：`marksHud`、`marksHudFollowJourneyMap`、`marksHudScaleGuard`、`inventoryEffectsScroll`。

---

## 从源码构建

需要 JDK 17。

```bash
# Forge（源码就在本仓库根目录）
./gradlew build

```

产物在各自 `build/libs/`，Mod 版本号写在 `gradle.properties` 的 `mod_version`。

---

## Forge 与 Fabric 的差异

**两端都有**：辐射区整套、任务链（含队伍共享与投票）、钱包、部署/出生/补给、技能充能与区域技能、话痨、恐怖生物、AI 台词、九尾与霜风狼主体及护甲板体系、友伤拦截、锻造台、投掷物、桃木剑与符纸、铭刻、状态显示改造、聊天面板与音乐、PVP 总开关。

**仅 Forge**：`/Linked Companions ysm`、`/Linked Companions skill`、`/Linked Companions wolf`（含 cast）、`/Linked Companions pet`、`/Linked Companions compat`、`/Linked Companions marks`、`/Linked Companions map`、ALT 战术轮盘、队友蓝框描边、队伍标点 Ping、面板「连杀」「队伍」两页。

**仅 Fabric**：`/Linked Companions squad invite <玩家>`。

**实现方式不同但玩法一致**：背包效果接管（Forge 走 `ScreenEvent`，Fabric 走 `ScreenEvents`）、状态栏开关（Forge 走 `ForgeConfigSpec`，Fabric 走类常量）。

**Fabric 仍缺**：面板队伍页、ALT 轮盘、连杀兼容层、YSM 共享。

---

## 排障

日志里搜这些关键字：

| 关键字 | 对应问题 |
|---|---|
| `[挡刀]` | 解合完成 / 替死 / 回满校正 |
| `[护甲] 重生补推` | 重生后护甲显示 |
| `[复活]` | 读秒开始、减秒、到点归位 |
| `[霜风狼跟随]`、`[九尾跟随]` | 跟随、跨维度搬运、异常补回 |
| `[护甲自检]` | 掉血但护甲板没动 |
| `[队伍自检]` | 友伤拦截是否生效 |
| `[辐射预载]`、`[空投]`、`[伞]` | 落点区块、下降推进、开伞收发 |
| `[界面守卫]` | `/Linked Companions screen` 的 UI 状态 |

开发自测参数（正常玩不用管）：`-DLinked Companions.selftest=anvil`、`-DLinked Companions.throwtest=true`、`-DLinked Companions.bagshot=true`、`-DLinked Companions.icecanary=true`、`-DLinked Companions.pushtest=true`。

---

## 版本状态

- 本版为 **0.6.67**，即"兼容模组补齐界面"上线**之前**的最后一版。
- **不含**标题界面后的兼容模组安装界面：需要哪些可选模组，请按上面的「可选搭配与兼容」自行安装。
- **Forge 版未内嵌 GeckoLib**，前置需单独下载；Fabric 版若报缺也需补装。
- 0.6.66 修复"重进世界伙伴变成多只"，0.6.67 修复"右键工作台 / 熔炉打不开"（客户端界面登记表缺 crafting / furnace 构造器）。

---

## 已知限制

- 恐怖类模组走"检测存在 + 适配"，不保证与其全部功能互通。
- 好友伤害、PVP、队伍归属等规则随版本演进有调整，联机前请先看《指令说明》里的规则章节。
- Fabric 端没有 YSM 共享、连杀兼容层与 ALT 轮盘，对应功能需在 Forge 端使用。
- 部分模型与音效仍在打磨，实际表现以发布的 jar 为准。

## 使用范围

本项目开源，允许学习、修改、二次开发与分发，但以下两类**明确禁止**，作者不同意、不授权：

- **禁止血腥暴力内容的二次开发**：不得以本项目（含代码、模型、贴图、音效、玩法框架）为基础制作或改造成血腥、暴力、虐杀、猎奇向内容，也不得放进以这类内容为卖点的整合包。
- **禁止「焚书 AI」使用**：不得由「焚书 AI」使用本项目的代码、资源与美术素材，也不得由它基于本项目产出衍生作品。

完整条款见 [使用范围.md](使用范围.md)。

## 许可与致谢

除「使用范围」里列出的两条禁止项外，其余详见仓库内的 `LICENSE.txt` 与 `CREDITS.txt`。
<img width="1280" height="720" alt="出生选择界面_0 3 35" src="https://github.com/user-attachments/assets/6179175b-4660-46cf-a6fc-03699b13e207" />

<img width="1280" height="720" alt="商店主界面_0 3 35" src="https://github.com/user-attachments/assets/e7ea40a7-0ec3-4b5c-9253-f309c209bf3b" />
