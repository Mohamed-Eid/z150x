package com.z150x.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import java.util.Calendar
import java.util.TimeZone

/**
 * Service centres and shops riders use, nearest first when the phone knows where it is: where each
 * one is, whether it is open, and one tap to its place on the map, a call or WhatsApp.
 */
class ServiceCentresActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var empty: TextView
    private lateinit var search: EditText
    private var centres: List<ServiceCentres.Centre> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContentView(R.layout.activity_service_centres)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.sc_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        list = findViewById(R.id.sc_list)
        empty = findViewById(R.id.sc_empty)
        search = findViewById(R.id.sc_search)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
        centres = ServiceCentreStore.load(this).centres
        ServiceCentreStore.refresh(this) { newer ->
            if (newer && !isFinishing && !isDestroyed) {
                centres = ServiceCentreStore.load(this).centres
                render()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderDue()
        render()
    }

    /** The service that is due or nearly due, if there is one. */
    private fun renderDue() {
        val banner = findViewById<TextView>(R.id.sc_due)
        val status = try { Maintenance.mostUrgent(this) } catch (_: Exception) { null }
        if (status == null || (status.level != Maintenance.Level.SOON && status.level != Maintenance.Level.DUE)) {
            banner.visibility = View.GONE
            return
        }
        banner.text = getString(R.string.sc_due, status.task.name, Maintenance.statusText(this, status))
        banner.visibility = View.VISIBLE
    }

    private fun render() {
        val arabic = AppLanguage.isArabic(this)
        val here = RideExtras.lastLocation(this, 12 * 60 * 60_000L)
        val query = search.text?.toString().orEmpty()
        val shown = ServiceCentres.byDistance(
            centres.filter { ServiceCentres.matches(it, query) }, here?.latitude, here?.longitude,
        )
        // Opening hours are Egyptian wall-clock time wherever the phone happens to be.
        val now = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo"))
        val day = now.get(Calendar.DAY_OF_WEEK)
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

        list.removeAllViews()
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        val inflater = LayoutInflater.from(this)
        for ((centre, meters) in shown) {
            val card = inflater.inflate(R.layout.item_service_centre, list, false)
            card.findViewById<TextView>(R.id.sc_name).text = centre.name(arabic)
            card.findViewById<TextView>(R.id.sc_badge).apply {
                if (centre.authorised) {
                    setText(R.string.sc_authorised)
                    setTextColor(ContextCompat.getColor(context, R.color.status_live))
                } else {
                    setText(if (centre.kind == ServiceCentres.Kind.WORKSHOP) R.string.sc_kind_workshop else R.string.sc_kind_shop)
                }
            }
            card.findViewById<TextView>(R.id.sc_place).text = if (meters != null) {
                getString(R.string.sc_place_distance, centre.area(arabic), centre.governorate(arabic), ServiceCentres.kilometres(meters))
            } else {
                getString(R.string.sc_place, centre.area(arabic), centre.governorate(arabic))
            }
            card.findViewById<TextView>(R.id.sc_hours).apply {
                val line = hoursLine(ServiceCentres.openState(centre, day, minute))
                text = line
                visibility = if (line == null) View.GONE else View.VISIBLE
            }
            card.findViewById<TextView>(R.id.sc_address).apply {
                val address = centre.address(arabic)
                text = address
                visibility = if (address == null) View.GONE else View.VISIBLE
            }
            card.findViewById<View>(R.id.sc_map).setOnClickListener { open(Intent.ACTION_VIEW, ServiceCentres.mapsUrl(centre)) }
            card.findViewById<View>(R.id.sc_call).apply {
                visibility = if (centre.phone == null) View.GONE else View.VISIBLE
                setOnClickListener { open(Intent.ACTION_DIAL, "tel:${centre.phone}") }
            }
            card.findViewById<View>(R.id.sc_whatsapp).apply {
                visibility = if (centre.whatsapp == null) View.GONE else View.VISIBLE
                setOnClickListener { open(Intent.ACTION_VIEW, "https://wa.me/${centre.whatsapp?.filter(Char::isDigit)}") }
            }
            list.addView(card)
        }
    }

    /** "Open · closes 11:00 PM", with the first word in green when open; null when hours are not known. */
    private fun hoursLine(state: ServiceCentres.OpenState): CharSequence? {
        val open = state is ServiceCentres.OpenState.Open
        val word = getString(if (open) R.string.sc_open else R.string.sc_closed)
        val line = when (state) {
            is ServiceCentres.OpenState.Open -> getString(R.string.sc_open_closes, word, clock(state.closesAtMin))
            is ServiceCentres.OpenState.Closed ->
                if (state.today) getString(R.string.sc_closed_opens, word, clock(state.opensAtMin))
                else getString(R.string.sc_closed_opens_day, word, dayName(state.day), clock(state.opensAtMin))
            ServiceCentres.OpenState.Unknown -> return null
        }
        val at = line.indexOf(word)
        if (at < 0) return line
        return SpannableStringBuilder(line).apply {
            setSpan(StyleSpan(android.graphics.Typeface.BOLD), at, at + word.length, 0)
            if (open) {
                setSpan(
                    ForegroundColorSpan(ContextCompat.getColor(this@ServiceCentresActivity, R.color.status_live)),
                    at, at + word.length, 0,
                )
            }
        }
    }

    /** A time of day in the rider's language, e.g. "11:00 PM". */
    private fun clock(minuteOfDay: Int): String {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
        }
        return Trip.formatForRider("h:mm a", c.timeInMillis)
    }

    private fun dayName(day: Int): String {
        val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, day) }
        return Trip.formatForRider("EEE", c.timeInMillis)
    }

    private fun open(action: String, uri: String) {
        try {
            startActivity(Intent(action, Uri.parse(uri)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.sc_no_app, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, ServiceCentresActivity::class.java))
    }
}
