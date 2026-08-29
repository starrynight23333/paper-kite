package com.starrynight.paperkite.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.starrynight.paperkite.service.ClipboardMonitorService

/**
 * 统一剪贴板写入入口：各界面不再各自 newPlainText/setPrimaryClip，
 * 复制行为（尤其是「复制历史不重复捕获置顶」）集中在一点，便于维护。
 */
object ClipboardUtils {

    /** 普通复制：新内容会被监控服务正常捕获入库。 */
    fun copy(context: Context, text: String, label: String = "text") {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /**
     * 复制库中已有记录的原文：标记为「App 内复制」，
     * 监控服务据此跳过捕获，避免复制历史又把该记录 bump 置顶。
     */
    fun copyFromHistory(context: Context, text: String, label: String = "text") {
        copy(context, text, label)
        ClipboardMonitorService.markAppCopied(text)
    }
}
