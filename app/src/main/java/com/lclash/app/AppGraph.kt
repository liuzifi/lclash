package com.lclash.app

import android.app.Application
import com.lclash.app.data.AppRepository
import com.lclash.app.service.ServiceController

/**
 * Manual dependency graph. Keeping it explicit avoids reflection-based DI and
 * keeps the release APK small and startup fast.
 */
object AppGraph {
    lateinit var application: Application
        private set

    val repository: AppRepository by lazy { AppRepository(application) }
    val controller: ServiceController by lazy { ServiceController(application) }

    fun init(app: Application) {
        application = app
    }
}
