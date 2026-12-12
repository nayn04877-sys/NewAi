package com.forgelab.ai

import android.app.Application
import androidx.work.Configuration
import com.forgelab.ai.core.AppGraph

class ForgeLabApp : Application(), Configuration.Provider {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.ensureStorage()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}
