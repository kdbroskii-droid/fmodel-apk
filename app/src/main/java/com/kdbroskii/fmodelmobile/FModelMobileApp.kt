package com.kdbroskii.fmodelmobile

import android.app.Application
import android.content.Context
import com.kdbroskii.fmodelmobile.data.AppSettings
import com.kdbroskii.fmodelmobile.data.AssetRepository
import com.kdbroskii.fmodelmobile.data.ContainerRepository
import com.kdbroskii.fmodelmobile.data.GameRepository
import com.kdbroskii.fmodelmobile.data.StaggeredAssetLoadScheduler
import com.kdbroskii.fmodelmobile.database.AppDatabase
import com.kdbroskii.fmodelmobile.database.ContainerDao
import com.kdbroskii.fmodelmobile.database.IndexedAssetDao
import com.kdbroskii.fmodelmobile.database.ScanDao
import com.kdbroskii.fmodelmobile.export.ExportManager
import com.kdbroskii.fmodelmobile.ftp.FtpConnectionManager
import com.kdbroskii.fmodelmobile.ftp.FtpFileBrowser
import com.kdbroskii.fmodelmobile.parser.ParserDispatcher
import com.kdbroskii.fmodelmobile.scanner.GameIdentifier
import com.kdbroskii.fmodelmobile.scanner.GameScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Application-wide singletons. Background indexing lives here so it outlives any one screen. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = AppSettings(context)
    val database: AppDatabase = AppDatabase.get(context)

    val ftp = FtpConnectionManager()
    val browser = FtpFileBrowser(ftp)

    private val scanDao = ScanDao(database)
    private val containerDao = ContainerDao(database)

    val assetRepository = AssetRepository(IndexedAssetDao(database))
    val containerRepository = ContainerRepository(containerDao)
    val gameRepository = GameRepository(GameScanner(browser, GameIdentifier(browser, ftp)), scanDao, containerDao)

    private val dispatcher = ParserDispatcher(ftp, assetRepository, settings)

    val scheduler = StaggeredAssetLoadScheduler(appScope, settings.batchSize) { container, onStage ->
        val info = dispatcher.process(container, onStage)
        containerRepository.record(container, info)
        info
    }

    val exportManager = ExportManager(context.applicationContext, assetRepository)
}

class FModelMobileApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
