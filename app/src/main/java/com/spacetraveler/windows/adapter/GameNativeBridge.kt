package com.spacetraveler.windows.adapter

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PatternMatcher
import com.spacetraveler.platform.DiagnosticsGate
import com.spacetraveler.windows.GameNativeAccess
import com.spacetraveler.windows.HeadsetPayload
import com.spacetraveler.windows.ProgramException
import com.spacetraveler.windows.ProgramIssue

/**
 * 与上游 v1.4.2 的 IntentLaunchManager 对接。外部包仅接收显式启动或 Steam 数字 ID。
 * 验证 Android 13+ 的正式签名，应用不接触 GameNative 的账户、游戏目录和用户输入。
 */
internal object GameNativeBridge {
    private const val PACKAGE = "app.gamenative"
    private const val PSP = "app.gamenative.psp"
    private const val LAUNCH_GAME = "app.gamenative.LAUNCH_GAME"
    private const val RELEASE = "https://github.com/utkarshdalal/GameNative/releases/tag/v1.4.2"

    // 上游 gamenative-v1.4.2.apk 的 API 33+ 正式签名（apksigner verify --print-certs）。
    private val signer = "84f18931feba0334b66e5d1fc94a3f396a77f2b384c4a5da90ec76c59cb629de"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** 普通版、临时 ARM 版和诊断版分别核对。临时版不接受调试签名。 */
    fun access(context: Context): GameNativeAccess {
        val manager = context.packageManager
        var installed = false
        fun check(target: String, verified: () -> Boolean): Boolean = try {
            manager.getPackageInfo(target, PackageManager.PackageInfoFlags.of(0))
            installed = true
            verified() && manager.getLaunchIntentForPackage(target)?.component?.packageName == target
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        val official = check(PACKAGE) {
            manager.hasSigningCertificate(PACKAGE, signer, PackageManager.CERT_INPUT_SHA256)
        }
        val pilot = HeadsetInstaller.payload(context)
        val spatial = if (pilot != null) check(HeadsetPayload.PACKAGE) {
            HeadsetInstaller.verified(manager, pilot)
        } else DiagnosticsGate.isEnabled(context) && check(PSP) {
            manager.checkSignatures(context.packageName, PSP) == PackageManager.SIGNATURE_MATCH
        }
        return GameNativeAccess.resolve(official, spatial, installed)
    }

    /** Bring the existing library task forward without issuing OPEN_LIBRARY or replacing its channel. */
    fun restoreSpatial(context: Context) {
        if (!access(context).spatial) throw ProgramException(ProgramIssue.UNAVAILABLE)
        val target = if (HeadsetInstaller.payload(context) != null) HeadsetPayload.PACKAGE else PSP
        context.startActivity(Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(target, "app.gamenative.MainActivity")
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        })
    }

    /** PSP 的平面安装窗口与飞船可同时处于前台，安装后未必收到 ON_RESUME。只监听目标包。 */
    fun watchPackage(context: Context, refresh: (GameNativeAccess) -> Unit): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart
                if (pkg != PACKAGE && pkg != PSP && pkg != HeadsetPayload.PACKAGE) return
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                // 广播只用于提示再次检查，是否可以启动以本机 PackageManager 的签名为准。
                refresh(access(context))
            }
        }
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
            addDataSchemeSpecificPart(PACKAGE, PatternMatcher.PATTERN_LITERAL)
            addDataSchemeSpecificPart(PSP, PatternMatcher.PATTERN_LITERAL)
            addDataSchemeSpecificPart(HeadsetPayload.PACKAGE, PatternMatcher.PATTERN_LITERAL)
        }
        return try {
            context.registerReceiver(receiver, packages, Context.RECEIVER_NOT_EXPORTED)
            val detach: () -> Unit = { context.unregisterReceiver(receiver) }
            detach
        } catch (_: SecurityException) {
            // 平台限制广播时，仍有前台刷新和点击时的签名复核。
            {}
        }
    }

    /** 打开安装入口或可信官方应用，由 Android 分配本机窗口。 */
    fun openRelease(context: Context) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** PSP 版只支持手动进入本机游戏库，默认不登录，不接收任何凭据或游戏编号。 */
    fun launchSpatial(
        context: Context, closed: () -> Unit, menu: (Long) -> Unit,
        visibility: (Boolean) -> Unit, mode: (Boolean) -> Unit,
    ): GameNativeChannel {
        if (!access(context).spatial) throw ProgramException(ProgramIssue.UNAVAILABLE)
        val target = if (HeadsetInstaller.payload(context) != null) HeadsetPayload.PACKAGE else PSP
        val uid = context.packageManager.getPackageUid(target, 0)
        val link = GameNativeChannel(uid, closed, mode, menu, visibility)
        val intent = Intent("app.gamenative.psp.OPEN_LIBRARY").apply {
            component = ComponentName(target, "app.gamenative.MainActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            link.bind(intent)
            context.startActivity(intent)
        } catch (failure: Exception) {
            link.end()
            throw failure
        }
        return link
    }

    /** 点击时重新核验签名，防止安装列表查询后被换包。 */
    fun launch(context: Context, steamId: Int?) {
        if (!access(context).official) throw ProgramException(ProgramIssue.UNAVAILABLE)
        val intent = if (steamId == null) {
            context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: throw ProgramException(ProgramIssue.UNAVAILABLE)
        } else {
            require(steamId > 0)
            Intent(LAUNCH_GAME).apply {
                component = ComponentName(PACKAGE, "app.gamenative.MainActivity")
                putExtra("app_id", steamId)
                putExtra("game_source", "STEAM")
            }
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
