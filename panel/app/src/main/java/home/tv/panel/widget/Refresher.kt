package home.tv.panel.widget

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.util.Xml
import home.tv.panel.data.Cache
import home.tv.panel.data.Http
import home.tv.panel.data.Level
import home.tv.panel.data.UrlConnectionHttp
import home.tv.panel.panel.Departures
import home.tv.panel.panel.Catalogue
import home.tv.panel.panel.Pace
import home.tv.panel.panel.Refresh
import home.tv.panel.panel.Work
import home.tv.panel.render.FrameStore
import home.tv.panel.render.Renderer
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Refreshes are paced by viewing, not by a timer: each picture the launcher loads asks for one, and [Pace] decides
 * whether the whole panel or only the departures page is due. While Home is hidden nothing loads pictures, so
 * nothing is fetched; the first picture after coming back starts a refresh and the next flips show it.
 */
object Refresher {
    const val TAG = "PanelRefresh"
    private const val SOURCES = "sources"
    private val JOBS = mapOf(Work.FULL to 1, Work.DEPARTURES to 2)
    /** Both kinds of work rewrite the manifest: one at a time. */
    private val busy = Mutex()

    fun framesDir(context: Context) = File(context.filesDir, "frames")

    fun request(context: Context, force: Boolean = false) {
        if (!force && busy.isLocked) return
        val settings = PanelSettings(context)
        val work = Pace.due(Instant.now(), settings.lastRender, settings.lastDepartures, settings.departures.on, force) ?: return
        val id = JOBS.getValue(work)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!force && scheduler.getPendingJob(id) != null) return
        val job = JobInfo.Builder(id, ComponentName(context, RefreshJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .build()
        scheduler.schedule(job)
    }

    fun workOf(jobId: Int): Work? = JOBS.entries.firstOrNull { it.value == jobId }?.key

    /** On its own thread, from [RefreshJob]. */
    suspend fun refresh(context: Context, work: Work) = busy.withLock {
        when (work) {
            Work.FULL -> full(context)
            Work.DEPARTURES -> departures(context)
        }
    }

    /** Fetch everything due, draw every picture, and tell the widget. */
    private suspend fun full(context: Context) {
        val clock = Clock.systemDefaultZone()
        val settings = PanelSettings(context)
        val assets = context.assets
        val levels = Level.parseAll(assets.open("maps/levels.json").bufferedReader().use { it.readText() })
        val catalogue = Catalogue.parse(assets.open("catalogue.json").bufferedReader().use { it.readText() })
        val http = UrlConnectionHttp()
        val radarCache = Cache(File(context.cacheDir, "radar"), http, clock, Refresh.RADAR_KEEP)
        val data = Refresh(sourceCache(context, http, clock), radarCache, levels, catalogue, { Xml.newPullParser() }, clock)
            .run(settings.forecast, settings.departures.shown)
        val store = FrameStore(framesDir(context))
        val before = store.read()
        val set = Renderer(assets, ZoneId.systemDefault()).render(data, settings.size, store)
        settings.lastRender = data.now
        if (set.departures) settings.lastDepartures = data.now
        settings.problems = data.problems
        data.problems.forEach { Log.w(TAG, it) }
        PanelWidget.framesChanged(context, set.columnChanged(before))
    }

    /**
     * Between full renders, the departures page alone, so its countdown keeps up. The picture is replaced in place
     * and read the next time the page comes round; the widget hears of it only when the page pans differently.
     * Marked as done before fetching: a stop that does not answer is asked again next minute, not on every flip.
     */
    private suspend fun departures(context: Context) {
        val settings = PanelSettings(context)
        val stop = settings.departures.shown ?: return
        val store = FrameStore(framesDir(context))
        val set = store.read() ?: return
        val clock = Clock.systemDefaultZone()
        settings.lastDepartures = clock.instant()
        val live = Departures.fetch(sourceCache(context, UrlConnectionHttp(), clock), stop)
        val now = clock.instant()
        val pan = Renderer(context.assets, ZoneId.systemDefault()).renderDepartures(live, settings.size, store, now)
        settings.lastDepartures = now
        val next = set.copy(version = set.version + 1, departures = true, pan = pan)
        if (!next.columnChanged(set)) return
        store.write(next)
        PanelWidget.columnChanged(context)
    }

    private fun sourceCache(context: Context, http: Http, clock: Clock) = Cache(File(context.cacheDir, SOURCES), http, clock)
}

class RefreshJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** The system may run both kinds at once in one service: each is stopped on its own. */
    private val running = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val work = Refresher.workOf(params.jobId) ?: return false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var retry = false
            try {
                Refresher.refresh(applicationContext, work)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e(Refresher.TAG, "$work refresh failed", failure)
                retry = work == Work.FULL
            } finally {
                running.remove(params.jobId)
            }
            jobFinished(params, retry)
        }
        running[params.jobId] = job
        job.start()
        return true
    }

    /** A full round that was stopped is tried again; a departures page is due again within the minute anyway. */
    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return Refresher.workOf(params.jobId) == Work.FULL
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
