package com.spacetraveler.windows.adapter

import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.windows.SpatialPad
import com.spacetraveler.windows.SpatialPadStream

/**
 * 每次平板点击建立一个新的双向通道，只交给同签名 PSP 包。两端都按发送 UID 复核。
 * 外部窗口退出或进程死亡只回收本次交接，过期消息不影响下一次飞行。
 */
internal class GameNativeChannel(
    private val expectedUid: Int,
    onClosed: () -> Unit,
    onMode: (Boolean) -> Unit,
    private val onMenu: (Long) -> Unit,
    private val onVisibility: (Boolean) -> Unit,
) {
    private var closed: (() -> Unit)? = onClosed
    private var mode: ((Boolean) -> Unit)? = onMode
    private var remote: Messenger? = null
    private val main = Handler(Looper.getMainLooper())
    private val stream = SpatialPadStream()
    private val death = IBinder.DeathRecipient { main.post { end() } }
    private val expired = Runnable { end() }
    private var exitRequested = false
    var supportsMenu = false
        private set
    private val receiver = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.sendingUid == expectedUid && closed != null) {
            when (msg.what) {
                CONNECT -> msg.replyTo?.let {
                    supportsMenu = msg.arg1 >= 2
                    attach(it)
                }
                MENU_DOWN -> if (supportsMenu && remote != null && !exitRequested) {
                    onMenu(msg.data.getLong("down", -1L))
                }
                VISIBILITY -> if (remote != null && !exitRequested && msg.arg1 in 0..1) {
                    onVisibility(msg.arg1 == 1)
                }
                CLOSED -> end()
                MODE -> if (remote != null) mode?.invoke(msg.arg1 == 1)
            }
        }
        true
    })

    fun bind(intent: Intent) {
        intent.putExtra(CHANNEL, receiver)
        main.postDelayed(expired, 30_000)
    }

    private fun attach(endpoint: Messenger) {
        if (endpoint == remote) return
        detach()
        remote = endpoint
        try {
            endpoint.binder.linkToDeath(death, 0)
            main.removeCallbacks(expired)
            stream.reset()
            send(Message.obtain(null, ACK))
            if (exitRequested) close()
        } catch (_: RemoteException) {
            end()
        }
    }

    fun frame(input: PadFrame) {
        if (remote == null || exitRequested) return
        val pad = SpatialPad.from(input)
        if (!stream.offer(pad, SystemClock.uptimeMillis())) return
        send(Message.obtain(null, PAD, pad.buttons, if (pad.connected) 1 else 0).apply {
            if (pad.connected) data.putFloatArray("axes", pad.axes())
        })
    }

    fun requestMode(game: Boolean) {
        if (supportsMenu && !exitRequested) send(Message.obtain(null, SET_MODE, if (game) 1 else 0, 0))
    }

    private fun send(message: Message) {
        try { remote?.send(message) } catch (_: RemoteException) { end() }
    }

    /** 启动尚未完成时也允许 HUD-4 退出。短暂保留收件端，以便关闭稍后才出现的窗口。 */
    fun close() {
        exitRequested = true
        closed = {}
        mode = null
        if (remote != null) {
            send(Message.obtain(null, EXIT))
            end()
        }
    }

    private fun detach() {
        remote?.binder?.let { runCatching { it.unlinkToDeath(death, 0) } }
        remote = null
    }

    fun end() {
        val notify = closed ?: return
        closed = null
        mode = null
        main.removeCallbacks(expired)
        detach()
        notify()
    }

    private companion object {
        const val CHANNEL = "com.spacetraveler.PSP_WINDOW_V1"
        const val CONNECT = 1
        const val CLOSED = 2
        const val ACK = 3
        const val EXIT = 4
        const val PAD = 5
        const val MENU_DOWN = 8
        const val SET_MODE = 9
        const val MODE = 7
        const val VISIBILITY = 10
    }
}
