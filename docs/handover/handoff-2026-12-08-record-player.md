# 交接：天体唱片机定名 + 生成唱片路径加固（2026-12-08 晚）

- 班次：模拟器开发（`EMULATOR`）。真机未开、未验。
- 本轮起点：用户报「添加音乐后，生成唱片导致 app 闪退」；本轮终点：查清"不是新 bug"、
  加固生成路径、定名、把已完成 / 未完成落成清单。

---

## 1. 变更内容

| # | 做了什么 | 为什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | 取证"生成唱片闪退" | 用户报第三次闪退 | `dumpsys activity exit-info` + `logcat -b crash` |
| 2 | 生成路径加固 | 异常从 Main 协程逃出就是进程级闪退；63 s 长任务可被连点并发 | `musicbox/adapter/MusicBoxSystem.kt`、`MusicBoxRecordStore.kt` |
| 3 | 补分段耗时日志 | "点了没反应"以前在日志里没有任何证据 | 同上（`生成分段` / `生成耗时`） |
| 4 | 定名「天体唱片机」+「唱片工作室」 | 用户定名，并要求装置与 app 分开 | `res/values/strings.xml`、`values-en/strings.xml`、`MusicBoxAppScreen.kt`（探针键） |
| 5 | 文档重画与补记 | 设计 §1 文件图有 11 个不存在的文件；收藏入口 / 召唤按钮 / 乐器设置三处"文档写了但代码没有" | `docs/design/celestial-music-box.md` §1 / §7.6 / §8.1 / §12 / §15 |
| 6 | 建开放任务表 | 用户要求把已完成 / 未完成分开记 | `docs/requirements/tasks-2026-12-08-record-player.md` |

### 关键代码改动（都在 `buildRecord` 这条路上）

```kotlin
// 1) 生成闸：同一颗天体一次只允许一张在生成
private val buildsInFlight = mutableSetOf<String>()

// 2) 未预期异常 → 类型化失败，不外抛到 Dispatchers.Main 协程
runCatching { withContext(Dispatchers.IO) { recordStore.build(...) } }
    .getOrElse { error ->
        Log.e(TAG, "MUSICBOX: 生成唱片抛出异常 $recordId", error)
        MusicBoxRecordStore.BuildResult.Failed(Reason.UNEXPECTED, error.javaClass.simpleName)
    }

// 3) finally 放闸：不管成功 / 失败 / 抛异常都要放
finally { buildsInFlight -= fingerprint }
```

挂库 / 上轨 / 草稿落盘 / 删除 / 解包音轨 / 绑音轨各自 `runCatching` + `Log.e`。

---

## 2. 开发总结（只写验证过的）

| 结论 | 证据 | 档位 |
| --- | --- | --- |
| **"生成唱片闪退"不是新 bug** | `exit-info`：`timestamp=2026-12-08 18:43:50 pid=22925 reason=8 (PERMISSION CHANGE) description=permissions revoked`；`logcat -b crash` 无 FATAL。是取证时 `pm revoke READ_MEDIA_AUDIO` 被系统杀进程 | `模拟器已验证` |
| 用户确认该现象出自那个窗口 | AskQuestion 回答「是的，就是那会儿消失的」 | 人工确认 |
| 加固后生成不崩 | 129 KB 音轨 47.7 s、40.4 MB 音轨 62.9 s，两次 PID 不变、无 `onStop …SpatialStubActivity`、无 FATAL；连点第二次被生成闸挡住 | `模拟器已验证` |
| 生成慢的原因不是写盘 | `生成分段 … 光栅=62149ms 读源=32ms 写盘=418ms 校验=254ms`；78.6 万纹素 ≈ 118 µs/px，与 256×128 全息贴图 0.5–4.8 s 交叉一致 | `模拟器已验证` |
| 定名已进包 | `:app:assembleDebug` 成功（1m 2s）；`aapt2 dump resources` → `string/app_musicbox` = `() "唱片工作室"` / `(en) "Record Studio"` | `模拟器已验证`（构建产物） |
| 索引一致 | `python tools/index/build_index.py --check` 退出码 0 | `模拟器已验证`（JVM） |
| 全量单测 | `.\gradlew.bat :app:testDebugUnitTest` → `BUILD SUCCESSFUL in 36s`（定名改动只碰资源与一处探针键，仍按纪律全量复跑） | `模拟器已验证`（JVM） |

**未验证（不要当成已完成）**：装机（收尾时模拟器已关，`adb devices` 空）、平板 5 字排版人眼、
真机全部项目、空间音频人耳、全息 5 cm 脱离手感。

---

## 3. 未完成工作

按 [`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md) 的编号：

| 顺序 | 任务 | 前置条件 |
| --- | --- | --- |
| 1 | **O1 产品收藏入口**（平板「附近天体 [收藏]」） | 可收藏判据纯函数已有；需要平板 UI 一行 + 宿主喂"最近天体" |
| 2 | **O2 召唤 / 收起天体唱片机按钮** | O1（否则没有可用收藏体） |
| 3 | **O5 配方级缓存**（用户已选方案） | 缓存目录 + `recipeVersion` 失效键 |
| 4 | **O4 生成进度反馈** | 分段日志已有，把阶段位号喂给面板 |
| 5 | **O3 乐器设置落盘 + 设置页** | 照 `NavSphereSettings` 的偏好键模式 |
| 6 | O6 / O7 全息 5 cm 脱离、改名对话框空间 IME | 需要人手 / 真机 |
| 7 | O8 导入 / 赠予 / 替换（P8） | 需要一条不用 `ACTION_OPEN_DOCUMENT` 的取文件路径 |
| 8 | O9 星环渲染 | 透明排序与缩略档的遮挡关系先定 |
| 9 | O10 三模式连播逐段取证 | `music play` + 长音轨 |
| 10 | O11–O16 真机验收 | **当轮必须有开发人员明确授权** |

---

## 4. 注意事项

1. **`pm revoke` 会杀进程**：在模拟器上取证权限分支时，`adb shell pm revoke <pkg> <perm>`
   会让系统按 `reason=8 (PERMISSION CHANGE)` 立刻杀进程，画面表现与"闪退"完全一样。
   要验"没权限"分支，优先用「授权后不清数据」或直接看代码分支，不要 revoke。
2. **63 s 是模拟器 CPU 的数**，不得当成真机预算（`shared-knowledge-base.mdc`）。
3. **`buildsInFlight` 是集合，不是标志位**：它是按天体指纹的闸；改成单布尔会让"不同天体并行生成"
   也被挡住，而那是允许的。
4. **定名只改产品名**：`musicbox` 包 / `MusicBox*` / `music` 调试动词**不要**跟着改，
   否则日志、索引、历史交接全部对不上。
5. **文档里的"器材名"要分三层**：天体唱片机（装置）/ 唱片工作室（app）/ 天体唱片（文件）。
   写"音乐盒"时先想清楚指的是哪一个，历史文档不改写。
6. 设计 §1 的文件图是本轮按实际文件重画的；后续改文件请同步那张图，
   它比 `docs/index/files.md` 更早被人读到。

## 5. 不要做

- ❌ 用 `ACTION_OPEN_DOCUMENT` / 任何外部 Activity 拿文件（[BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md)：会把整个 Stage 拆掉）
- ❌ 让 `scope.launch`（`Dispatchers.Main`）里的异常逃出去
- ❌ 把 `BodyBake` 的 1024×512 烘焙挪到主线程，或为了"快点出片"降低分辨率而不做人眼 A/B
- ❌ 在真机未授权时跑 `adb -s <真机>` 的命令
- ❌ 把模拟器的 63 s / 帧率写成真机结论
