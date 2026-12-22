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
import okhttp3.Dns
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 轻量 3 分钟 DNS 内存缓存（上限 512 域名）：
 * - 并发搜书/验货复用同域名解析结果，消除重复系统 getaddrinfo 阻塞与无线电唤醒；
 * - 失败绝不负缓存，过期自动重查，兼容 Wi-Fi/5G 与 VPN 切换。
 */
private class CachingDns(
    private val ttlMs: Long = 3 * 60 * 1000L,
    private val maxEntries: Int = 512
) : Dns {
    private data class Entry(val addresses: List<InetAddress>, val expiresAtMs: Long)
    private val cache = ConcurrentHashMap<String, Entry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return cached.addresses
        }
        val resolved = Dns.SYSTEM.lookup(hostname)
        if (resolved.isNotEmpty()) {
            if (cache.size >= maxEntries) {
                cache.entries.removeIf { it.value.expiresAtMs <= now }
                if (cache.size >= maxEntries) cache.clear()
            }
            cache[hostname] = Entry(resolved, now + ttlMs)
        } else {
            cache.remove(hostname)
        }
        return resolved
    }
}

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
            maxRequests = 128
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .dns(CachingDns())
            .connectionPool(ConnectionPool(48, 3, TimeUnit.MINUTES))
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
