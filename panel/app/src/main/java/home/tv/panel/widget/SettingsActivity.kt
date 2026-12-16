package home.tv.panel.widget

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import home.tv.panel.R
import home.tv.panel.data.FetchException
import home.tv.panel.data.Geocoding
import home.tv.panel.data.Stop
import home.tv.panel.data.Transit
import home.tv.panel.data.UrlConnectionHttp
import home.tv.panel.data.parsed
import home.tv.panel.panel.ForecastChoice
import home.tv.panel.panel.ForecastMode
import home.tv.panel.panel.Site
import home.tv.panel.panel.StopChoice
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The panel's settings, from the App library: map time, the forecast's place, the departures' stop, and the last refresh's state. */
class SettingsActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = UrlConnectionHttp()
    private lateinit var settings: PanelSettings
    private lateinit var mapTime: Button
    private lateinit var forecast: Button
    private lateinit var departures: Button
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        settings = PanelSettings(this)
        mapTime = findViewById(R.id.mapTime)
        forecast = findViewById(R.id.forecast)
        departures = findViewById(R.id.departures)
        status = findViewById(R.id.status)

        mapTime.setOnClickListener {
            val choices = PanelSettings.LAYOUTS.keys.toList()
            settings.mapSeconds = choices[(choices.indexOf(settings.mapSeconds) + 1) % choices.size]
            PanelWidget.updateAll(this)
            show()
        }
        forecast.setOnClickListener {
            val current = settings.forecast
            val modes = ForecastMode.entries.filter { it != ForecastMode.PLACE || current.place != null }
            settings.forecast = current.copy(mode = modes[(modes.indexOf(current.mode) + 1) % modes.size])
            Refresher.request(this, force = true)
            show()
        }
        departures.setOnClickListener {
            val current = settings.departures
            settings.departures = current.copy(on = !current.on)
            Refresher.request(this, force = true)
            show()
        }
        findViewById<Button>(R.id.refresh).setOnClickListener {
            Refresher.request(this, force = true)
            status.text = getString(R.string.refreshing)
        }
        searchOn(findViewById(R.id.search), findViewById(R.id.results)) { query, field, results ->
            find(query, field, results, Geocoding.url(query), Geocoding::parse, { it.label }) { found ->
                settings.forecast = ForecastChoice(ForecastMode.PLACE, Site(found.name, found.point))
                forecast
            }
        }
        searchOn(findViewById(R.id.stopSearch), findViewById(R.id.stopResults)) { query, field, results ->
            val choose = { stop: Stop ->
                settings.departures = StopChoice(true, stop)
                departures
            }
            val label = { stop: Stop -> getString(R.string.stop_label, stop.name, stop.id) }
            val id = Transit.stopId(query)
            if (id != null) find(query, field, results, Transit.stopUrl(id), { listOfNotNull(Transit.parseStop(it)) }, label, choose)
            else find(query, field, results, Transit.stopsUrl(query), Transit::parseStops, label, choose)
        }
        show()
    }

    private fun searchOn(field: EditText, results: LinearLayout, search: (String, EditText, LinearLayout) -> Unit) {
        field.setOnEditorActionListener { view, action, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (action != EditorInfo.IME_ACTION_SEARCH && !enter) return@setOnEditorActionListener false
            if (view.text.isNotBlank()) {
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
                search(view.text.toString(), field, results)
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Lists what [url] finds for [query] in [results] as buttons labelled by [label]; [choose] stores the pick and
     * names the button that takes the focus back. A pick empties [field] for the next search.
     */
    private fun <T> find(query: String, field: EditText, results: LinearLayout, url: String, parse: (String) -> List<T>, label: (T) -> String, choose: (T) -> Button) {
        results.removeAllViews()
        results.addView(line(getString(R.string.searching)))
        scope.launch {
            val found = try {
                http.parsed(url, parse)
            } catch (failure: FetchException) {
                results.removeAllViews()
                results.addView(line(getString(R.string.search_failed, failure.message)))
                return@launch
            }
            results.removeAllViews()
            if (found.isEmpty()) results.addView(line(getString(R.string.nothing_found, query)))
            found.forEach { item ->
                results.addView(Button(this@SettingsActivity, null, 0, R.style.Panel_Choice).apply {
                    text = label(item)
                    setOnClickListener {
                        val back = choose(item)
                        Refresher.request(this@SettingsActivity, force = true)
                        field.text.clear()
                        results.removeAllViews()
                        show()
                        back.requestFocus()
                    }
                })
            }
            results.getChildAt(0)?.takeIf { it is Button }?.requestFocus()
        }
    }

    private fun line(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
    }

    private fun show() {
        mapTime.text = getString(R.string.map_time, settings.mapSeconds)
        val choice = settings.forecast
        forecast.text = when (choice.mode) {
            ForecastMode.FOLLOW -> getString(R.string.forecast_follow)
            ForecastMode.BASEL -> getString(R.string.forecast_basel)
            ForecastMode.PLACE -> getString(R.string.forecast_place, choice.place?.name.orEmpty())
        }
        val stop = settings.departures
        departures.text = if (stop.on) getString(R.string.departures_on, getString(R.string.stop_label, stop.stop.name, stop.stop.id)) else getString(R.string.departures_off)
        val last = settings.lastRender
        val updated = last?.let { getString(R.string.updated, it.atZone(ZoneId.systemDefault()).format(CLOCK)) } ?: getString(R.string.never_updated)
        val problems = settings.problems
        status.text = if (problems.isEmpty()) updated else (listOf(updated, resources.getQuantityString(R.plurals.problems, problems.size, problems.size)) + problems).joinToString("\n")
    }

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    }
}
