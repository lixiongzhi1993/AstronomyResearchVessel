package com.spacetraveler.browser.adapter

import android.content.Context
import android.util.Log
import com.spacetraveler.browser.RemoteDrive
import com.spacetraveler.browser.RemoteDriveKind
import com.spacetraveler.browser.normalizeRemoteEndpoint
import com.spacetraveler.browser.remoteDriveDefaultLabel
import org.json.JSONArray
import org.json.JSONObject

/**
 * 网络磁盘的**本机配置存储**（`SharedPreferences` + JSON）。
 *
 * ## 口令存在哪
 *
 * 存在本应用的私有 `SharedPreferences` 里（`Context.MODE_PRIVATE`），不写日志、不上传、
 * 不进 `docs/`。这不是"加密存储"：设备已解锁且应用被 root 时能读出来。这条限制写在
 * 说明里而不是假装安全 —— 真要更强的保护得引 `EncryptedSharedPreferences`（新依赖 + 密钥库），
 * 当前版本没做。
 *
 * ## 为什么不用数据库
 *
 * 配置条目是个位数、整体一次读写，JSON 足够；引 Room 会多一条编译期注解处理器链。
 *
 * @param context 任意上下文（内部只用 `applicationContext`）
 */
class RemoteDriveStore(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /**
     * 读出全部磁盘。
     *
     * 单条解析失败**跳过而不是整体失败**：手改过 JSON、或某条缺字段时，
     * 其余磁盘仍然可用（"一条坏了全都没了"是最糟的降级）。
     */
    fun list(): List<RemoteDrive> {
        val raw = prefs.getString(KEY_DRIVES, null) ?: return emptyList()
        return runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        decode(item)?.let { add(it) }
                    }
                }
            }
            .onFailure { Log.w(TAG, "BROWSER: 读网络磁盘配置失败 -> ${it.message}") }
            .getOrDefault(emptyList())
    }

    /** 新增 / 覆盖一台磁盘（按 [RemoteDrive.id] 去重）。 */
    fun save(drive: RemoteDrive, previousId: String? = null) {
        val next = (list().filterNot { it.id == drive.id || it.id == previousId } + drive).sortedBy { it.label }
        write(next)
    }

    /** 删除一台磁盘。 */
    fun remove(id: String) {
        write(list().filterNot { it.id == id })
    }

    /**
     * 按**用户输入**建一台磁盘（界面用它，ID 由 `kind` + 规范化地址给出）。
     *
     * @return 地址为空或解析不出时 `null`
     */
    fun create(
        kind: RemoteDriveKind,
        rawEndpoint: String,
        username: String,
        password: String,
        label: String,
    ): RemoteDrive? {
        val endpoint = normalizeRemoteEndpoint(kind, rawEndpoint) ?: return null
        return RemoteDrive(
            id = "${kind.name.lowercase()}|$endpoint",
            kind = kind,
            label = label.ifBlank { remoteDriveDefaultLabel(kind, endpoint) },
            endpoint = endpoint,
            username = username,
            password = password,
        )
    }

    private fun write(drives: List<RemoteDrive>) {
        val array = JSONArray()
        drives.forEach { array.put(encode(it)) }
        prefs.edit().putString(KEY_DRIVES, array.toString()).apply()
    }

    private fun encode(drive: RemoteDrive): JSONObject =
        JSONObject()
            .put("id", drive.id)
            .put("kind", drive.kind.name)
            .put("label", drive.label)
            .put("endpoint", drive.endpoint)
            .put("username", drive.username)
            .put("password", drive.password)
            .put("rootPath", drive.rootPath)

    private fun decode(json: JSONObject): RemoteDrive? {
        val id = json.optString("id").takeIf { it.isNotBlank() } ?: return null
        val kind =
            runCatching { RemoteDriveKind.valueOf(json.optString("kind")) }.getOrNull() ?: return null
        val endpoint = json.optString("endpoint").takeIf { it.isNotBlank() } ?: return null
        return RemoteDrive(
            id = id,
            kind = kind,
            label = json.optString("label").ifBlank { remoteDriveDefaultLabel(kind, endpoint) },
            endpoint = endpoint,
            username = json.optString("username"),
            password = json.optString("password"),
            rootPath = json.optString("rootPath"),
        )
    }

    private companion object {
        const val TAG = "SpaceTraveler"

        /** 偏好文件名：与其它模块分开，避免误清。 */
        const val PREF_NAME = "browser_remote_drives"

        /** 整张磁盘表的键（值是 JSON 数组）。 */
        const val KEY_DRIVES = "drives"
    }
}
