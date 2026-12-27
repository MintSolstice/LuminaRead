package com.luminaread.app

import android.app.Application
import android.content.ComponentCallbacks2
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
        // 绑定离线预打包资产（768px 无缝纸/木纹 WebP、512px 天光纸纹、256x2 物理薄膜干涉 LUT、OpenCC 二进制短语词典）与封面色持久化缓存
        com.luminaread.app.core.reader.PaperTextureHelper.initAssets(this)
        com.luminaread.app.core.reader.ChineseConverter.initAssets(this)
        com.luminaread.app.ui.glass.ThinFilmLutPalette.loadFromAssets(this)
        com.luminaread.app.ui.theme.CoverPaletteExtractor.initDiskCache(this)
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // 派生图片专用客户端：
        // 1. 取消 14s 总时长硬杀，避免高清彩漫大图加载断流；
        // 2. 全局封面智能防盗链拦截器：自动补全移动端浏览器 UA/Accept、重写番茄 403/过期签名图床、
        //    自动匹配大厂 CDN 官方 Referer，并在 403/401 时自动无 Referer 重试、HTTPS 握手失败回退 HTTP。
        val imageHttpClient = container.okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val orig = chain.request()
                val rawUrl = orig.url.toString()
                val rewrittenUrl = com.luminaread.app.core.source.CoverUrlResolver.rewriteByteDanceNovelCover(rawUrl)
                val officialRef = com.luminaread.app.core.source.CoverUrlResolver.inferOfficialReferer(rewrittenUrl)

                val reqBuilder = orig.newBuilder().url(rewrittenUrl)
                if (orig.header("User-Agent").isNullOrBlank()) {
                    reqBuilder.header("User-Agent", com.luminaread.app.core.source.CoverUrlResolver.DEFAULT_MOBILE_UA)
                }
                if (orig.header("Accept").isNullOrBlank()) {
                    reqBuilder.header("Accept", com.luminaread.app.core.source.CoverUrlResolver.DEFAULT_IMAGE_ACCEPT)
                }
                if (officialRef != null) {
                    // 大厂 CDN 强制使用对应官方 Referer，防止书架野源 Referer 误伤 403
                    reqBuilder.header("Referer", officialRef)
                } else if (orig.header("Referer").isNullOrBlank()) {
                    reqBuilder.header("Referer", "${orig.url.scheme}://${orig.url.host}/")
                }

                val firstReq = reqBuilder.build()
                val firstResp = try {
                    chain.proceed(firstReq)
                } catch (sslErr: javax.net.ssl.SSLException) {
                    if (rewrittenUrl.startsWith("https://")) {
                        val httpFallback = firstReq.newBuilder()
                            .url("http://${rewrittenUrl.removePrefix("https://")}")
                            .build()
                        return@addInterceptor chain.proceed(httpFallback)
                    }
                    throw sslErr
                }

                // 若因防盗链策略返回 403/401，剥离 Referer 自动重试一次（兼容禁止外链 Referer 的图床）
                if ((firstResp.code == 403 || firstResp.code == 401) && firstReq.header("Referer") != null) {
                    firstResp.close()
                    val noRefReq = firstReq.newBuilder().removeHeader("Referer").build()
                    return@addInterceptor chain.proceed(noRefReq)
                }
                firstResp
            }
            .build()
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    // v3.3.1 收敛至 28MB 安全天花板（真机 ADB meminfo 实测 84 张封面占 58.7MB Native，压降常驻 PSS 与 RSS 峰值）
                    .maxSizeBytes(28L * 1024 * 1024)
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

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            // 退后台立即释放纸面纹理、天光背景纹理与 Coil 位图内存缓存，压降后台 Bitmap 驻留峰值（对齐 bitmap-memory-analyzer 最佳实践）
            runCatching {
                com.luminaread.app.core.reader.PaperTextureHelper.clearCache()
            }
            runCatching {
                com.luminaread.app.ui.glass.clearBackdropSkyGrainCache()
            }
            runCatching {
                SingletonImageLoader.get(this).memoryCache?.clear()
            }
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            runCatching {
                com.luminaread.app.core.reader.ChineseTypesetter.trimMemory()
            }
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                runCatching {
                    SingletonImageLoader.get(this).memoryCache?.clear()
                }
            }
        }
    }
}
