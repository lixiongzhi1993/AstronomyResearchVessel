# BUG-0396 · Release 打包因 SMB 依赖缺少 java.rmi.UnmarshalException 中断

| 项 | 值 |
| --- | --- |
| 首次记录、最后更新 | 2026-12-16 |
| 状态 | 缺类已修复，真实共享兼容性待验证 |
| 复现次数 | 1 |
| 影响模块 | Android Release 构建、浏览器 SMB 共享枚举 |
| 回归锁 | 运行 `:app:assembleRelease` 并检查 R8 输出 |
| 相关文档 | [地球唱片交付报告](../changes/2026-12-16-earth-record.md)、[多媒体浏览器](../design/multimedia-browser.md) |

## 1. 现象

`:app:minifyReleaseWithR8` 报告 `Missing class java.rmi.UnmarshalException`，构建中断。Debug 打包和 Release 资源合并均可完成。日志指向 SMB 依赖，音乐资源的内容校验已经通过。

## 2. 复现条件

Windows 构建机，在引入 `com.rapid7.client:dcerpc:0.12.13` 且尚未配置该单类规则的版本上运行 `.\gradlew.bat :app:assembleRelease`。不需要连接共享服务器。

## 3. 根因

`SmbClient.listShares` 通过 `getShares1` 枚举共享。检查依赖字节码可见，`com.rapid7.client.dcerpc.messages.RequestResponse.unmarshal` 在返回码后仍有未读字节时会构造 `java.rmi.UnmarshalException`。Android 平台缺少这个类型。仅运行 Debug 构建和宿主 JVM 测试无法覆盖 Release 的 R8 类解析。

## 4. 临时处理

按开发人员确认和 `missing_rules.txt` 建议，在 [app/proguard-rules.pro](../../app/proguard-rules.pro) 仅追加 `-dontwarn java.rmi.UnmarshalException`。保留 R8 和对其他缺失类型的诊断，不使用包级通配符。

## 5. 验证

已核对 R8 的原始建议和依赖字节码。仅添加该单类规则后，R8、Release lint 与 `:app:assembleRelease` 全部通过，生成未签名 APK。未连接 SMB 服务器验证共享列表和异常响应处理。

### 2026-12-16 运行时复核

在 API 36 模拟器上通过 app_process 加载已安装的 com.spacetraveler APK 和独立 D8 测试类。继承 RequestResponse，将 unmarshalResponse 留空以隔离返回码处理，调用 unmarshal(PacketInput(ByteArrayInputStream(...)))。未连接 SMB 服务。

| 输入 | Android ART 结果 |
| --- | --- |
| 4 个零字节（仅成功返回码） | 正常完成 |
| 5 个零字节（返回码后多一个字节） | NoClassDefFoundError，Failed resolution of: Ljava/rmi/UnmarshalException; |

完整 JBR 21 上相同输入分别正常完成和抛出 UnmarshalException。限制为 java.base 时，JVM 在两组输入上都提前报缺类，不能据此推断 Android 正常分支失败。

BrowserHubPage 中 listShares 调用由 runCatching 包裹，remoteFailure 在此情形下提示手动填写共享路径。未观察到应用崩溃，也未做界面端到端验证。手动填写路径后通过 SMBJ 连接共享，不调用该枚举方法。

## 6. 最终修复与复测

移除 Rapid7 dcerpc 和单类放行规则。SmbClient 复用 SMBJ 登录会话，SmbShareEnumerator 负责 SRVSVC 绑定、分片和分页，ShareNdr 只处理 [NetrShareEnum](https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-srvs/c4a98e7b-d416-439c-97bd-4d9f52f8ba52) 第一级信息。响应截断、长度越界和尾部多余字节均以 IOException 拒绝。

1. 运行 `:app:testDebugUnitTest --tests "*SmbShareEnumeratorTest"`。5 项用例在宿主 JVM 和 API 36 模拟器 ART 上均通过。模拟器通过 app_process 加载测试 DEX，使用合成响应，未连接真实共享。
2. 运行 `:app:assembleRelease :app:assembleDebug`，确认 R8、Release lint 和打包成功。检查两个 APK 的全部 DEX，均不含旧依赖路径和 java.rmi.UnmarshalException 描述符。
3. 用测试账号在 Windows 和 NAS 上检查中文共享、分页、权限被拒绝时的手动路径、选择子目录和播放。

## 7. 踩坑教训

如果只能留一句，`-dontwarn` 只放行构建诊断，不能提供运行时缺少的类型。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-16 | Windows | 打包 Release | Debug 不走此 R8 检查 | 按 R8 建议仅放行该类 |

## 9. 未决与边界

PICO 真机和实际 Windows、NAS 服务端尚未联调。模拟器用例验证编解码与异常处理，不覆盖 SMB 协商、命名管道访问及实际服务器权限。
