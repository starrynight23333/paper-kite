package com.starrynight.paperkite.shizuku

import android.app.Service
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.os.IBinder
import android.util.Log

private const val TAG = "ShizukuClipboard.UserService"
// UserService 以 UID 2000 (shell) 运行，需使用 shell 的包名
private const val PACKAGE_NAME = "com.android.shell"

/**
 * 运行在 Shizuku 进程（UID shell/root）中的剪贴板服务。
 *
 * 在 Shizuku 进程中无隐藏 API 限制，可通过反射直接访问 `IClipboard`，
 * 从而绕过 Android 10+ 后台无法读取剪贴板的限制。
 *
 * 注意：Shizuku 的 `bindUserService` 要求此类必须是真正的 [Service]，
 * 由 [onBind] 返回 AIDL Stub。不能直接让类继承 AIDL Stub——那会让系统
 * 无法实例化（lint 报 Instantiatable），Shizuku 绑定也永远连不上。
 */
class ClipboardUserService : Service() {

    private val binder = ClipboardBinder()

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        // 当 Shizuku 以 root 权限运行时，UserService 进程继承 UID 0。
        // 剪贴板服务校验 callingPackage 对应的 UID 是否匹配 Binder.getCallingUid()，
        // "com.android.shell"(UID 2000) 与 root(UID 0) 不匹配，导致访问被拒绝。
        // 修复：将进程身份从 root 切换到 shell。
        if (android.os.Process.myUid() == 0) {
            try {
                @Suppress("DEPRECATION")
                android.system.Os.setgid(2000)
                @Suppress("DEPRECATION")
                android.system.Os.setuid(2000)
                Log.i(TAG, "Switched UID/GID from root(0) to shell(2000)")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to switch UID from root to shell", e)
            }
        }
    }

    private class ClipboardBinder : IClipboardUserService.Stub() {

        private var clipboardService: Any? = null
        private var clipboardBinder: IBinder? = null

        @Synchronized
        private fun getClipboardService(): Any? {
            val cachedBinder = clipboardBinder
            if (clipboardService != null && cachedBinder != null &&
                cachedBinder.isBinderAlive && cachedBinder.pingBinder()
            ) {
                return clipboardService
            }
            clipboardService = null
            clipboardBinder = null
            return try {
                val serviceManager = Class.forName("android.os.ServiceManager")
                val getService = serviceManager.getMethod("getService", String::class.java)
                val binder = getService.invoke(null, "clipboard") as? IBinder ?: return null
                val iClipboardStub = Class.forName("android.content.IClipboard\$Stub")
                val asInterface = iClipboardStub.getMethod("asInterface", IBinder::class.java)
                clipboardBinder = binder
                clipboardService = asInterface.invoke(null, binder)
                clipboardService
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get clipboard service", e)
                null
            }
        }

        private fun findAndInvokeMethod(clipboard: Any, methodName: String): Any? {
            val clazz = clipboard.javaClass
            val methods = clazz.methods
                .filter { it.name == methodName }
                .sortedByDescending { it.parameterCount }

            for (method in methods) {
                val params = method.parameterTypes
                val args = buildArgs(params) ?: continue
                for (i in params.indices) {
                    if (params[i] == String::class.java) {
                        args[i] = PACKAGE_NAME
                        break
                    }
                }
                try {
                    return method.invoke(clipboard, *args)
                } catch (e: Exception) {
                    // 某个重载参数不匹配时不要中断，继续尝试其余重载。
                    Log.e(TAG, "Failed to invoke $methodName with ${params.size} params, trying next overload", e)
                }
            }
            Log.e(TAG, "No suitable method found: $methodName")
            return null
        }

        private fun buildArgs(paramTypes: Array<Class<*>>): Array<Any?>? {
            return try {
                paramTypes.map { type ->
                    when {
                        type == String::class.java -> null
                        type == Int::class.javaPrimitiveType || type == Int::class.java -> 0
                        type == Long::class.javaPrimitiveType || type == Long::class.java -> 0L
                        type == Boolean::class.javaPrimitiveType || type == Boolean::class.java -> false
                        else -> return null
                    }
                }.toTypedArray()
            } catch (_: Exception) {
                null
            }
        }

        override fun getPrimaryClipText(): String {
            return try {
                val clipboard = getClipboardService() ?: return ""
                val clip = findAndInvokeMethod(clipboard, "getPrimaryClip") as? ClipData
                if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0).text?.toString() ?: ""
                } else {
                    ""
                }
            } catch (e: Exception) {
                Log.e(TAG, "getPrimaryClipText failed", e)
                ""
            }
        }

        override fun hasPrimaryClipText(): Boolean {
            return try {
                val clipboard = getClipboardService() ?: return false
                val desc = findAndInvokeMethod(clipboard, "getPrimaryClipDescription") as? ClipDescription
                desc?.hasMimeType("text/*") ?: false
            } catch (e: Exception) {
                Log.e(TAG, "hasPrimaryClipText failed", e)
                false
            }
        }

        override fun init(callerToken: IBinder) {
            try {
                callerToken.linkToDeath({
                    Log.i(TAG, "Caller process died, exiting UserService")
                    System.exit(0)
                }, 0)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to link to caller token death", e)
            }
        }

        override fun isClipboardServiceHealthy(): Boolean {
            if (getClipboardService() == null) return false
            val binder = clipboardBinder ?: return false
            return try {
                binder.isBinderAlive && binder.pingBinder()
            } catch (_: Exception) {
                false
            }
        }

        override fun destroy() {
            Log.i(TAG, "UserService destroy called, exiting process")
            clipboardService = null
            clipboardBinder = null
            System.exit(0)
        }
    }
}
