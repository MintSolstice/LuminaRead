package com.luminaread.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.luminaread.app.data.db.LuminaDatabase
import com.luminaread.app.data.prefs.ReaderPreferences
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 懒加载依赖容器。
 * 注意：严禁在 Application.onCreate() 中初始化 Rhino JS 引擎或解压离线词典，保证冷启动极速轻盈。
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val database: LuminaDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LuminaDatabase.create(appContext)
    }

    val readerPreferences: ReaderPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReaderPreferences(appContext)
    }

    val okHttpClient: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val dispatcher = Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

class LuminaApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // 派生图片专用客户端：取消 14s 总时长硬杀，避免高清彩漫大图加载到一半断流
        val imageHttpClient = container.okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_covers").toOkioPath())
                    .maxSizeBytes(160L * 1024 * 1024)
                    .build()
            }
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageHttpClient }))
            }
            .build()
    }
}
