package com.voxly.data.remote

import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Maps network exceptions to user-readable Chinese messages.
 *
 * Shared by all online source repositories (previously a byte-identical
 * private extension copy-pasted into itunes/musicbrainz/netease/qqmusic).
 */
internal fun Throwable.toUserFriendlyError(): String {
    val message = this.message ?: "Unknown error"

    if (this is SSLException ||
        message.contains("chain validation failed", ignoreCase = true) ||
        message.contains("SSL", ignoreCase = true) &&
        (message.contains("validation", ignoreCase = true) ||
            message.contains("certificate", ignoreCase = true))
    ) {
        return "网络连接失败：SSL 证书验证错误。请检查设备日期/时间设置，或联系网络管理员。"
    }

    if (this is UnknownHostException || message.contains("Unable to resolve host", ignoreCase = true)) {
        return "网络连接失败：无法解析服务器地址。请检查网络连接。"
    }

    if (message.contains("timeout", ignoreCase = true)) {
        return "网络连接超时：请检查网络连接后重试。"
    }

    if (message.contains("Connection refused", ignoreCase = true)) {
        return "网络连接被拒绝：请稍后重试。"
    }

    return message
}
