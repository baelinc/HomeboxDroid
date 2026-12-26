package app.homeboxdroid

import android.app.Application
import app.homeboxdroid.data.AttachmentOpener
import app.homeboxdroid.data.HomeboxClient
import app.homeboxdroid.data.ProductLookup
import app.homeboxdroid.data.ReceiptScanner
import app.homeboxdroid.data.Repository
import app.homeboxdroid.data.SessionStore
import app.homeboxdroid.data.Updater
import app.homeboxdroid.data.db.AppDatabase
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient

class HomeboxApp : Application(), ImageLoaderFactory {
    lateinit var session: SessionStore
        private set
    lateinit var http: OkHttpClient
        private set
    lateinit var client: HomeboxClient
        private set
    lateinit var repository: Repository
        private set
    lateinit var updater: Updater
        private set
    lateinit var productLookup: ProductLookup
        private set
    lateinit var attachmentOpener: AttachmentOpener
        private set
    lateinit var receiptScanner: ReceiptScanner
        private set

    override fun onCreate() {
        super.onCreate()
        session = SessionStore(this)

        // Adds the bearer token, but only for requests that go to the configured Homebox server.
        val auth = Interceptor { chain ->
            val s = session.current
            val req = chain.request()
            if (s.token.isNotBlank() && req.header("Authorization") == null &&
                s.serverUrl.isNotBlank() && req.url.toString().startsWith(s.serverUrl)
            ) {
                chain.proceed(req.newBuilder().header("Authorization", s.token).build())
            } else {
                chain.proceed(req)
            }
        }
        http = OkHttpClient.Builder()
            .addInterceptor(auth)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
        client = HomeboxClient(session, http)
        repository = Repository(this, session, client, AppDatabase.get(this))
        updater = Updater(this, http)
        productLookup = ProductLookup(client, http)
        attachmentOpener = AttachmentOpener(this, http)
        receiptScanner = ReceiptScanner(this)
    }

    /** Coil loads item photos through the same authenticated client. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(http)
        .respectCacheHeaders(false)
        .crossfade(true)
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("img"))
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }
        .build()
}
