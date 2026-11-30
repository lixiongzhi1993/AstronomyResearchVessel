# 天体研发分支规范（`lab/celestial-lab`）

- 生效日期：2026-11-30
- 适用对象：在 `labs/celestial-lab` 工作树里推进**天体登陆 / 天体外观**研发的会话
- 主分支负责人：负责把分支成果**按类别**集成回 `feature/tiered-rendering`
- 配套口径：[`landing-and-terrain.md` §3.1](../design/landing-and-terrain.md)、
  [`changes/2026-11-30-celestial-landing-permission-and-lab-branch.md`](../changes/2026-11-30-celestial-landing-permission-and-lab-branch.md)

---

## 1. 为什么有这条分支

主分支的登陆验收只覆盖**类地行星**。气巨 / 冰巨 / 恒星 / 黑洞的近域画面还在研发，
继续挂在主分支上等于把未验收的画面当可用功能（违反 `first-principles.mdc` 原则 1）。

所以：

| 分支 | 负责 | 不负责 |
| --- | --- | --- |
| `feature/tiered-rendering`（主） | 类地行星的登陆与外观、所有已验收功能、**集成** | 非类地天体的近域研发 |
| `lab/celestial-lab`（lab） | 气巨 / 冰巨 / 恒星 / 黑洞的登陆与外观研发、验收取证 | 类地行星的回归修复（那些直接在主分支修） |

**一句话**：lab 是**实现**分支，主分支是**验收与集成**分支。

---

## 2. 目录与分支形态

lab 是**同一个 git 仓库的第二个工作树**（不是独立仓库、不是拷贝）：

```
E:\pico\SpaceTraveler                  ← 主工作树（feature/tiered-rendering）
E:\pico\SpaceTraveler\labs\celestial-lab  ← lab 工作树（lab/celestial-lab）
```

两个工作树共享同一个 `.git` 对象库：lab 里能直接 `merge` 主分支，主分支也能直接
`merge` lab，**不需要远端、不需要打补丁**。

### 2.1 主分支侧的一次性设置（已完成）

```powershell
# 1) labs/ 是工作树目录，不是待入库内容
Add-Content .gitignore "`n# 天体研发 worktree（另一个工作树，不随主分支入库）`n/labs/`n"

# 2) 从主分支当前提交拉出 lab 工作树与分支
git worktree add labs/celestial-lab -b lab/celestial-lab HEAD
```

> **为什么不建独立仓库**：独立仓库要靠手工对拷同步，代码会立刻漂移；而本项目
> 已经吃过"两处各写一份"的亏（`shared-knowledge-base.mdc` 的指针原则同理）。

### 2.2 在 lab 工作树里开工前

```powershell
cd labs/celestial-lab
git status                 # 确认在 lab/celestial-lab
git log --oneline -3       # 确认基点
```

**不要**在 lab 工作树里切换回主分支（会让两个工作树检出同一分支，git 会拒绝）。
换分支只能在各自的工作树里换。

### 2.3 不要同时构建

两个工作树的 `build/` 是分开的，但 Gradle 用户级缓存是共用的。**同一时刻只跑一个构建**，
否则会出现"两个 daemon 抢同一个缓存"的偶发失败（日志里表现为 `Timeout waiting to lock`）。

---

## 3. 谁能改什么

### 3.1 lab 里**必须**改的那一行

```kotlin
// app/src/main/java/com/spacetraveler/planet/LandingPermission.kt
val enabled: Set<LandingBodyClass> = LandingBodyClass.entries.toSet()
```

同时**必须**把 `LandingPermissionTest` 的口径断言改成 lab 版本：

```kotlin
assertEquals(LandingBodyClass.entries.toSet(), LandingPermission.enabled)
```

> 这条测试是**分支口径锁**，不是代码质量的装饰。主分支版本锁"只有类地行星"，
> lab 版本锁"全集"——两边都改对了才说明开关没有漏翻。

### 3.2 lab 允许改的范围

| 范围 | 举例 |
| --- | --- |
| 非类地天体的 painter / 下降剖面 / 外观 | `blackhole/`、`atmosphere/`、`surface/GasGiantSurfacePainter.kt`、`star/PhotosphereSurfacePainter.kt` |
| 近域判据里**只对非类地天体生效**的分支 | `advanceSurfaceShellBand` 里气巨云顶判据、`SurfaceBandAssembly.painter` 的中心天体分支 |
| 两份 GLSL 的非岩质分支 | `planetSurface.glsl` / `planetSurfaceLite.glsl` 的 `psGasSea` / `psGasApplyDescent` |
| 新增的非类地天体专用文件 | 新模块目录、新纯函数、新单测 |
| lab 自己的文档 | `docs/labs/` 下的实现笔记、`docs/changes/` 的 lab 修改报告 |

### 3.3 lab **不改**的东西（改了会在集成时成为硬冲突）

| 不碰 | 原因 |
| --- | --- |
| `settings.gradle.kts` / `gradle/libs.versions.toml` / SDK 版本 | 换版本会让两边产物不可比；确需换，先在主分支做 |
| 类地行星的地形 / 云 / 光路代码 | 属主分支已验收范围；要改先回主分支 |
| `LandingPermission` 的**类别枚举**（不是 `enabled`） | 加类别会同时影响主分支的闸与测试 |
| 资产清单与 `editor-asset` 的构建产物 | 分支产物无法验证主分支可用性 |
| `docs/index/` 的手写探针 | 索引按分支各自维护，见 §5.3 |

### 3.4 共享热点文件（改之前先读主分支最近提交）

| 文件 | 为什么是热点 |
| --- | --- |
| `tablet/PortholeEditorHost.kt` | 15 k 行组合根，两边都会在这里接线 |
| `tablet/surface/SurfaceBandAssembly.kt` | T2 的几何与 painter 装配 |
| `surface/SurfaceBand.kt` | 分带边界与回滞 |
| `universe/PlanetLanding.kt` | 半径 / 视觉档的唯一真值 |
| `planet/LandingVisualProfile.kt` | 视觉档枚举 |

规则：**改热点文件的提交必须小而单一**（一个提交只做一件事），提交信息写清
"改的是哪个类别 / 哪一条判据"。集成时按 hunk 取舍，大杂烩提交无法拆分。

---

## 4. 同步与集成

### 4.1 上游 → lab（每轮开工第一步）

```powershell
cd labs/celestial-lab
git fetch --all
git merge feature/tiered-rendering      # 同一个仓库，直接按分支名合
```

- 有冲突：**以主分支为准**解决冲突，再重跑本节 §5 的验收。
- 不要 `rebase` 主分支到 lab 上（会把 lab 的提交改写成主分支历史里没有的哈希，
  集成时无法按提交追溯）。

### 4.2 lab → 主分支（按**类别**集成，一次一类）

集成单位不是"一次大合并"，而是"一个类别的完成态"：

| 步骤 | 动作 |
| --- | --- |
| 1 | lab 里该类别的验收全部为 `模拟器已验证`（§5），且 `LandingPermissionTest` 已改成"只多开这一类" |
| 2 | 主分支新增一次提交：把该类别的代码合进来，**只把 `enabled` 加这一类** |
| 3 | 主分支把 `LandingPermissionTest` 的期望集合改成"类地 + 这一类" |
| 4 | 主分支重跑模拟器 A/B（不得引用 lab 的截图当证据） |
| 5 | 写完 `docs/changes/` 集成报告，更新索引 |

```powershell
# 主工作树里
git merge --no-ff lab/celestial-lab
```

> **为什么按类别**：四类天体的接触面、painter、出舱口径完全不同。一次全合进来，
> 出问题无法定位是哪一类带崩的，也无法单独回滚。

### 4.3 禁止的同步方式

- ❌ 把 lab 的整个工作树拷回主分支（`/labs/` 已被忽略，拷进来会变成未跟踪文件）
- ❌ 在 lab 里直接改主分支的已验收文件后"顺便合并"
- ❌ 用 `git push --force` 或改写共享历史

---

## 5. 验收门槛（与主分支同一套，不另立标准）

### 5.1 代码级

| 门槛 | 判据 |
| --- | --- |
| 编译 | `.\gradlew.bat :app:compileDebugKotlin` 退出码 0 |
| 单测 | `.\gradlew.bat :app:testDebugUnitTest` 全绿；非类地天体的新判据必须有纯函数测试 |
| 索引 | `python tools/index/build_index.py --check` 退出码 0（见 §5.3） |
| 文档 | 改设计写 `docs/changes/`；改缺陷写 `docs/bugs/`；平台事实回写 `docs/knowledge-base/` |

### 5.2 模拟器级（**唯一**的验收路径，与主分支一致）

lab 的验收必须走**同一套模拟器路径**，不得用离线光栅代替"画面成立"的结论：

| 纪律 | 出处 |
| --- | --- |
| 每个机位前 `egress` → `board` 重建 Stage，否则长跑后截图冻结 | KB C93；P2-B10 报告 |
| 先 `porthole side` 读到 `显示=星空 Portal=开`；`DETACHED_GLASS` 时拍到的是静态房间 | `P2-B10` / 气巨雾距报告 |
| `am start` 必须带 `--ez com.spacetraveler.extra.OPEN_STAGE true` | 交接的取证坑 |
| 判据用**窗区读数**，整幅差分只能作辅证 | 同上 |
| 出舱取证先 `avatar travel` 离开 ≥ 15 m，再 `surface world ship off` | `skill-triggers.mdc` |
| 不读 / 不解析录像内容，除非负责人明确要求 | `emulator-video` 技能 |

**lab 分支的额外要求**：每次放开一类天体，必须在主分支同机位、同指令下复测一次，
因为集成后会走**主分支**的组合根（`LandingPermission` 之外的所有代码都应是同一份）。

### 5.3 索引

`docs/index/` 按分支各自维护：

- lab 里新增 `.kt` 文件 / 类 / 函数 ⇒ 提交前 `build_index.py` 重生成并 `--check`；
- 集成时主分支**重新生成一次**索引（不要直接把 lab 的 `symbols.json` 合进来，
  两边的提交集合不同）。

---

## 6. 提交规范

| 项 | 要求 |
| --- | --- |
| 提交前缀 | `lab(gas-giant):` / `lab(blackhole):` / `lab(star):` / `lab(ice-giant):` |
| 原子性 | 一个提交只做一件事；热点文件（§3.4）的改动必须能单独读懂 |
| 说明 | 正文写"原来是什么 / 现在是什么 / 依据是哪个实测"，与 `docs/changes/` 报告对应 |
| 不留半成品 | 未验证的分支路径要么有编译期开关兜底，要么写清 `未验证` 并列出判据 |
| 不提交 | `.tmp-shots/`、`artifacts/`、`build/`、模拟器截图、logcat 落盘 |

---

## 7. 分支生命周期

| 阶段 | 条件 |
| --- | --- |
| 存活 | 还有未验收的天体类别 |
| 收缩 | 每集成一类，lab 保留该类的实现以便回改，但**不再改进主分支已验收的代码** |
| 关闭 | 四类全部集成完毕，或负责人决定放弃某一类 ⇒ `git worktree remove labs/celestial-lab`，保留分支一个月供追溯 |

关闭前必须：主分支 `--check` 通过、四类都有 `模拟器已验证` 的读证、本规范原文归档。

---

## 8. 开工 / 提交 / 集成清单

**开工**

```
[ ] 在 lab 工作树（不是主工作树）
[ ] git merge feature/tiered-rendering 已跑过、无冲突
[ ] LandingPermission.enabled 已是 lab 版本（全集）
[ ] LandingPermissionTest 的期望集合与开关一致
[ ] 本轮要验证的天体类别与判据已写进 docs/changes/
```

**提交**

```
[ ] 编译通过；相关单测通过
[ ] 非类地天体的新判据有纯函数测试
[ ] 热点文件的改动是小而单一的提交
[ ] 索引 --check 通过
[ ] 截图 / 录像没有入库
```

**集成（主分支侧）**

```
[ ] 该类别的验收是 模拟器已验证（真机项另注未验证）
[ ] enabled 只新增这一类；测试期望同步
[ ] 主分支模拟器复测通过
[ ] docs/changes/ 集成报告 + 索引 --check
```
