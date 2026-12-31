package com.spacetraveler.windows.adapter

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.spacetraveler.windows.HeadsetPayload
import com.spacetraveler.windows.ProgramException
import com.spacetraveler.windows.ProgramIssue
import com.spacetraveler.windows.checkProgram
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The manifest overlay supplies both pins only in an explicitly selected pilot build.
 * Stage directly into PackageInstaller so no public copy or writable APK path is needed.
 */
internal object HeadsetInstaller {
    private const val META = "com.spacetraveler.headset.GAME_NATIVE"
    private const val ASSET = "headset/GameNative.apk"
    private val waiting = mutableMapOf<Int, CompletableDeferred<Int>>()

    fun payload(context: Context): HeadsetPayload? {
        val info = context.packageManager.getApplicationInfo(
            context.packageName, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
        )
        return HeadsetPayload.parse(info.metaData?.getString(META))
    }

    fun verified(manager: PackageManager, pins: HeadsetPayload): Boolean {
        val app = manager.getApplicationInfo(HeadsetPayload.PACKAGE, PackageManager.ApplicationInfoFlags.of(0))
        return app.enabled && app.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 &&
            manager.hasSigningCertificate(HeadsetPayload.PACKAGE, pins.certificate, PackageManager.CERT_INPUT_SHA256)
    }

    /** Upgrade the older pilot only with the same signer and a fresh system confirmation. */
    fun needsUpdate(manager: PackageManager, pins: HeadsetPayload): Boolean {
        val version = manager.getPackageInfo(HeadsetPayload.PACKAGE, PackageManager.PackageInfoFlags.of(0)).longVersionCode
        return version < HeadsetPayload.WINDOW_VISIBILITY_VERSION && verified(manager, pins)
    }

    /** Never replace a different signer, disabled / debug application, current build or newer version. */
    suspend fun install(context: Context, pins: HeadsetPayload): Boolean {
        val manager = context.packageManager
        try {
            checkProgram(needsUpdate(manager, pins), ProgramIssue.DAMAGED)
        } catch (_: PackageManager.NameNotFoundException) {
            // First install.
        }
        // On PICO, declining the source dialog can close both system activities without a
        // PackageInstaller result. Ask before creating a session or copying the embedded APK.
        // Returning always leaves the tile enabled. Only a new tap may start installation.
        if (!manager.canRequestPackageInstalls()) {
            openSourceSettings(context)
            throw ProgramException(ProgramIssue.INSTALL_SOURCE)
        }
        val installer = manager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(HeadsetPayload.PACKAGE)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            context.assets.openFd(ASSET).use { setSize(it.length) }
        }
        val id = installer.createSession(params)
        val result = CompletableDeferred<Int>()
        waiting[id] = result
        // API 35 requires a mutable status callback. Its explicit, non-exported target accepts only
        // an outstanding session with the same id, and never forwards data from the guest APK.
        val callback = PendingIntent.getBroadcast(
            context, id, Intent(context, HeadsetInstallResult::class.java).setAction("arv.install.$id"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        var successful = false
        try {
            installer.openSession(id).use { session ->
                withContext(Dispatchers.IO) {
                    context.assets.open(ASSET).use { input ->
                        session.openWrite("base.apk", 0, -1).use { output ->
                            pins.transfer(input, output)
                            session.fsync(output)
                        }
                    }
                }
                session.commit(callback.intentSender)
            }
            val status = withTimeoutOrNull(300_000L) { result.await() }
            when (status) {
                PackageInstaller.STATUS_SUCCESS -> {
                    checkProgram(verified(manager, pins) && !needsUpdate(manager, pins), ProgramIssue.DAMAGED)
                    successful = true
                    return true
                }
                PackageInstaller.STATUS_FAILURE_ABORTED -> return false
                PackageInstaller.STATUS_FAILURE_STORAGE -> throw ProgramException(ProgramIssue.STORAGE)
                PackageInstaller.STATUS_FAILURE_BLOCKED -> throw ProgramException(ProgramIssue.INSTALL_SOURCE)
                else -> throw ProgramException(ProgramIssue.UNAVAILABLE)
            }
        } finally {
            waiting.remove(id)
            callback.cancel()
            if (!successful) runCatching { installer.abandonSession(id) }
        }
    }

    fun receive(context: Context, message: Intent) {
        val id = message.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val result = waiting[id] ?: return
        if (message.action != "arv.install.$id" || result.isCompleted) return
        val status = message.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            result.complete(status)
            return
        }
        val confirmation = message.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        if (confirmation == null || runCatching {
            context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isFailure) result.complete(PackageInstaller.STATUS_FAILURE_BLOCKED)
    }

    fun openSourceSettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

internal class HeadsetInstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HeadsetInstaller.receive(context, intent)
}
