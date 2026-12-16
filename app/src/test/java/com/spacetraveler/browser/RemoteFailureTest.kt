package com.spacetraveler.browser

import com.spacetraveler.browser.adapter.remoteFailure
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteFailureTest {
    @Test fun webDavErrors() {
        for ((code, hint) in mapOf("401" to "登录名", "403" to "权限", "404" to "路径", "405" to "列目录", "503" to "稍后")) {
            assertTrue(remoteFailure(Exception("PROPFIND / -> HTTP $code")).contains(hint))
        }
        assertTrue(remoteFailure(Exception("HTTP 401 Digest")).contains("Digest"))
    }

    @Test fun nestedSmbErrors() {
        for ((status, hint) in mapOf("LOGON_FAILURE" to "登录名", "WRONG_PASSWORD" to "密码错误",
            "ACCOUNT_LOCKED_OUT" to "锁定", "BAD_NETWORK_NAME" to "共享名", "ACCESS_DENIED" to "权限")) {
            assertTrue(remoteFailure(Exception("SMB", Exception("STATUS_$status"))).contains(hint))
        }
        assertTrue(remoteFailure(Exception("STATUS_ACCESS_DENIED"), true).contains("手动"))
    }
}
