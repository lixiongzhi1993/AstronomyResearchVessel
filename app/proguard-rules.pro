# 与 PICO 官方示例一致：release 构建保留默认优化规则

# ─────────────────────────────────────────────────────────────────────────────
# GeckoView 内部类必须整体保留（2026-12-17 真机实测）
# ─────────────────────────────────────────────────────────────────────────────
# release 开启 R8 后启动约 400 ms 在 launcher 线程 SIGSEGV（libxul.so 空指针）。
# GeckoView AAR 自带 proguard.txt 只保留 org.mozilla.geckoview.** 与带
# @WrapForJNI / @JNITarget 注解的成员，org.mozilla.gecko.** 下的内部类仍被
# 重命名 / 裁剪（实测 454 个类改名，XPCOMEventTarget.<clinit> 等被删）；
# 原生代码通过 JNI / 反射访问这些成员失败即崩溃。debug（不混淆）正常。
# 与 Igalia/wolvic PR #1998、mozilla/geckoview#254 的修复一致。
-keep class org.mozilla.gecko.** { *; }

# ─────────────────────────────────────────────────────────────────────────────
# R8 的「缺失类」不是警告而是**构建失败**（AGP 8.x）
# ─────────────────────────────────────────────────────────────────────────────
# 2026-12-10 实测：`:app:minifyReleaseWithR8` 直接 FAILED，报
# `ERROR: Missing classes detected while running R8`，产物是
# `app/build/outputs/mapping/release/missing_rules.txt`（AGP 自动生成）。
# 也就是说 release 包从 snakeyaml / smbj 进依赖起就**一直出不来**，只是此前没人跑 `assembleRelease`。
#
# 这些类在 Android 上根本不存在，对应的代码路径我们也不用：
# - `java.beans.*` / `javax.el.*`：snakeyaml 的 JavaBean Introspector 与 YAML 表达式脚本
#   （我们只用 `Yaml().load` 读纯映射，见 `tablet/...` 的配置读取）；
# - `org.ietf.jgss.*`：smbj 的 Kerberos/GSSAPI 认证分支（我们只用 NTLM 账号密码）。
# 按 AGP 自己生成的清单原样抄进来 —— 不要凭印象删改，下次升级依赖时先看 missing_rules.txt。
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn javax.el.BeanELResolver
-dontwarn javax.el.ELContext
-dontwarn javax.el.ELResolver
-dontwarn javax.el.ExpressionFactory
-dontwarn javax.el.FunctionMapper
-dontwarn javax.el.ValueExpression
-dontwarn javax.el.VariableMapper
-dontwarn org.ietf.jgss.GSSContext
-dontwarn org.ietf.jgss.GSSCredential
-dontwarn org.ietf.jgss.GSSException
-dontwarn org.ietf.jgss.GSSManager
-dontwarn org.ietf.jgss.GSSName
-dontwarn org.ietf.jgss.Oid
