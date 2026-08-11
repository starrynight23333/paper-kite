package com.starrynight.paperkite

import android.app.Application
import android.util.Log
import com.starrynight.paperkite.data.db.DatabaseHelper
import com.starrynight.paperkite.data.preference.AppPreferences
import com.starrynight.paperkite.data.repository.ClipRepository
import com.starrynight.paperkite.data.repository.TagRepository
import com.starrynight.paperkite.util.AppLogger

class PaperKiteApp : Application() {

    lateinit var dbHelper: DatabaseHelper
        private set
    lateinit var clipRepository: ClipRepository
        private set
    lateinit var tagRepository: TagRepository
        private set
    lateinit var preferences: AppPreferences
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppLogger.init(this)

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
    }

    companion object {
        lateinit var instance: PaperKiteApp
            private set
    }
}
