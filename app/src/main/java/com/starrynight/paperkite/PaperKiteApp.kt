package com.starrynight.paperkite

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import com.starrynight.paperkite.data.db.DatabaseHelper
import com.starrynight.paperkite.data.preference.AppPreferences
import com.starrynight.paperkite.data.repository.ClipRepository
import com.starrynight.paperkite.data.repository.TagRepository
import com.starrynight.paperkite.util.AppLogger
import com.starrynight.paperkite.util.Constants

class PaperKiteApp : Application() {

    lateinit var dbHelper: DatabaseHelper
        private set
    lateinit var clipRepository: ClipRepository
        private set
    lateinit var tagRepository: TagRepository
        private set
    lateinit var preferences: AppPreferences
        private set

    /** App 是否处于前台（有任一 Activity 处于 started）。供监控服务据此省电。 */
    @Volatile
    var isForeground: Boolean = false
        private set
    private var startedActivityCount = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppLogger.init(this)
        registerLifecycleCallbacks()

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            AppLogger.e("App", "FATAL CRASH", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }

        try {
            dbHelper = DatabaseHelper(this)
            clipRepository = ClipRepository(dbHelper)
            tagRepository = TagRepository(dbHelper)
            preferences = AppPreferences(this)
            AppLogger.i("App", "初始化成功 | DB=${dbHelper.writableDatabase.path}")
        } catch (e: Exception) {
            AppLogger.e("App", "初始化失败", e)
            throw e
        }
        // 应用主题模式（须在 Activity 创建前设置默认夜间模式）
        applyThemeMode()
    }

    /** 通过 Activity 起止计数维护前台状态，无需额外依赖。 */
    private fun registerLifecycleCallbacks() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
                isForeground = startedActivityCount > 0
            }
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                startedActivityCount--
                isForeground = startedActivityCount > 0
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** 按用户偏好设置默认夜间模式（跟随系统/浅色/深色）。 */
    fun applyThemeMode() {
        val mode = when (preferences.themeMode) {
            Constants.THEME_MODE_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            Constants.THEME_MODE_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    companion object {
        lateinit var instance: PaperKiteApp
            private set
    }
}
