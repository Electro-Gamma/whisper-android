package com.whispercppdemo

import android.app.Application
import android.content.Context
import com.whispercppdemo.data.AppDatabase
import com.whispercppdemo.data.AppSettings
import com.whispercppdemo.data.Personalization
import com.whispercppdemo.engine.WhisperEngine
import com.whispercppdemo.jobs.JobQueue
import com.whispercppdemo.record.RecordingController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Process-wide objects shared by the screens, the background service and the voice keyboard. */
class AppGraph(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = AppSettings(app)
    val db: AppDatabase by lazy { AppDatabase(app) }
    val personalization: Personalization by lazy { Personalization(db) }
    val engine = WhisperEngine(app, settings)
    val jobs: JobQueue by lazy { JobQueue(app, scope, engine, db, personalization, settings) }
    val recorder: RecordingController by lazy { RecordingController(app, scope, jobs) }

    init {
        scope.launch(Dispatchers.IO) { personalization.reload() }
    }
}

class WhisperApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

val Context.appGraph: AppGraph
    get() = (applicationContext as WhisperApp).graph
