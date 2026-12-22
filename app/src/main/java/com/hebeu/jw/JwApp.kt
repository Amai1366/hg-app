package com.hebeu.jw

import android.app.Application

class JwApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 通知广播也会冷启动进程，不能在这里取消它刚要投递的定时任务。
        container.reminders.ensureChannel()
    }
}
