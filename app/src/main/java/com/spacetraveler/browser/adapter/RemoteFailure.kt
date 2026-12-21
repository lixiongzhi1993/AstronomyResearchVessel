package com.spacetraveler.browser.adapter

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal fun remoteFailure(error: Throwable, listingShares: Boolean = false): String {
    val causes = generateSequence(error) { it.cause }.take(8).toList()
    val detail = causes.joinToString(" ") { it.message.orEmpty() }.uppercase()
    val http = Regex("""HTTP (\d{3})""").find(detail)?.groupValues?.get(1)
    val login = "登录失败，请核对登录名和密码。"
    val denied = "没有读取权限，请检查账号的共享和文件夹权限。"
    val manual = "无法列出共享文件夹，请手动填写 smb://主机/共享名 后登录。"
    return when {
        causes.any { it is UnknownHostException } -> "找不到服务器，请检查主机名或改用 IP 地址。"
        causes.any { it is SocketTimeoutException || it is java.util.concurrent.TimeoutException } ->
            "连接超时，请检查服务器地址、端口和局域网连接。"
        causes.any { it is NoRouteToHostException } -> "无法到达服务器，请检查网络和设备是否在线。"
        causes.any { it is ConnectException } -> "无法连接，请确认服务已开启且端口正确。"
        causes.any { it is SSLException } -> "HTTPS 握手失败，请检查证书信任、主机名及 HTTPS 端口。"
        http == "401" && "DIGEST" in detail && "BASIC" !in detail ->
            "服务器要求 Digest 认证，当前仅支持 Basic 认证（HTTP 401）。"
        http == "401" -> "$login 请确认 WebDAV 支持 Basic 认证（HTTP 401）。"
        http == "403" -> "$denied（HTTP 403）"
        http == "404" -> "找不到 WebDAV 目录，请检查服务路径（HTTP 404）。"
        http == "405" || http == "501" -> "服务器不支持列目录，请检查 WebDAV 服务地址（HTTP $http）。"
        http == "429" -> "请求过于频繁，请稍后再试（HTTP 429）。"
        http?.startsWith("5") == true -> "服务器处理请求失败，请稍后重试（HTTP $http）。"
        "ACCOUNT_LOCKED_OUT" in detail -> "账号已锁定，请稍后再试或联系管理员解锁。"
        "ACCOUNT_DISABLED" in detail -> "账号已停用，请联系管理员。"
        "ACCOUNT_EXPIRED" in detail -> "账号已过期，请联系管理员。"
        "PASSWORD_EXPIRED" in detail || "PASSWORD_MUST_CHANGE" in detail -> "请先在服务器上更新登录密码。"
        "NO_SUCH_USER" in detail -> "登录名不存在，请检查账号和域名。"
        "WRONG_PASSWORD" in detail -> "登录密码错误。Windows 请使用账户密码，不能使用 PIN。"
        "LOGON_FAILURE" in detail || "0XC000006D" in detail || "0XC000006A" in detail ->
            "$login Windows 请使用账户密码，不能使用 PIN。"
        "BAD_NETWORK_NAME" in detail -> "找不到该共享，请核对共享名，或重新读取共享列表。"
        "OBJECT_PATH_NOT_FOUND" in detail || "OBJECT_NAME_NOT_FOUND" in detail -> "找不到文件夹，请核对共享下的目录路径。"
        "ACCESS_DENIED" in detail || "0XC0000022" in detail ->
            if (listingShares) "服务器拒绝列出共享，请手动填写共享路径并检查账号权限。" else denied
        listingShares -> manual
        else -> error.message?.take(240) ?: "连接失败，请检查地址和服务器设置。"
    }
}
