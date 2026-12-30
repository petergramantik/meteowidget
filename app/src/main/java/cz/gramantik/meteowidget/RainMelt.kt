package cz.gramantik.meteowidget

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.max

/**
 * Rozpozná falešný „déšť“ z tající námrazy (jasno po mrazu, slunce, předpověď sucho).
 * Srážky během takové epizody se nepočítají do denního úhrnu.
 */
object RainMelt {
    enum class Event { NONE, RAIN_START, MAYBE_MELT }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("meteo", Context.MODE_PRIVATE)

    /** Vypadá to na tání námrazy, ne na déšť? */
    fun likely(ctx: Context, w: Weather): Boolean {
        val fc = try { ForecastFull.load(ctx) } catch (e: Exception) { null } ?: return false
        val now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        val near = fc.hours.filter { !it.time.isBefore(now.minusHours(1)) && !it.time.isAfter(now.plusHours(1)) }
        if (near.isEmpty()) return false
        val dry = near.all { it.precip < 0.1 && it.snow < 0.1 && it.prob < 20 }
        if (!dry) return false
        val sunny = (w.lightKlux ?: 0.0) >= 15.0 || (w.uv ?: 0.0) >= 1.0
        val t = System.currentTimeMillis()
        val frost = try { MeteoDb.get(ctx).extreme("tout", t - 12 * 3_600_000L, t, false)?.second } catch (e: Exception) { null }
        val thaw = frost != null && frost <= 0.0 && (w.tempOut ?: -99.0) > 0.0
        return sunny || thaw
    }

    /** Volá se při každém stažení dat ze stanice. */
    fun update(ctx: Context, w: Weather): Event {
        val s = sp(ctx)
        val e = s.edit()
        val today = LocalDate.now().toString()
        var meltMm = if (s.getString("meltDate", null) == today) s.getFloat("meltMm", 0f).toDouble() else 0.0
        if (s.getString("meltDate", null) != today) e.putString("meltDate", today)
        val rate = w.rainRate ?: 0.0
        val total = w.rainDay ?: 0.0
        val lastTotal = s.getFloat("meltLastTotal", total.toFloat()).toDouble()
        val inc = if (total > lastTotal) total - lastTotal else 0.0
        var active = s.getBoolean("meltActive", false)
        val wasOn = s.getBoolean("rainWasOn", false)
        val now = System.currentTimeMillis()
        var ev = Event.NONE
        if (rate > 0) {
            if (active) {
                meltMm += inc
                if (!likely(ctx, w)) {
                    // už to nevypadá na tání -> skutečný déšť
                    active = false
                    ev = Event.RAIN_START
                } else if (!s.getBoolean("meltWarned", false) && now - s.getLong("meltStart", now) > 30 * 60_000L) {
                    e.putBoolean("meltWarned", true)
                    ev = Event.MAYBE_MELT
                }
            } else if (!wasOn) {
                if (likely(ctx, w)) {
                    active = true
                    meltMm += inc
                    e.putLong("meltStart", now).putBoolean("meltWarned", false)
                } else ev = Event.RAIN_START
            }
            e.putBoolean("rainWasOn", true)
        } else {
            if (active) meltMm += inc
            active = false
            e.putBoolean("rainWasOn", false)
        }
        e.putBoolean("meltActive", active)
            .putFloat("meltMm", meltMm.toFloat())
            .putFloat("meltLastTotal", total.toFloat())
            .apply()
        return ev
    }

    fun isActive(ctx: Context) = sp(ctx).getBoolean("meltActive", false)

    private fun meltToday(ctx: Context): Double {
        val s = sp(ctx)
        return if (s.getString("meltDate", null) == LocalDate.now().toString()) s.getFloat("meltMm", 0f).toDouble() else 0.0
    }

    /** Denní úhrn bez roztáté námrazy. */
    fun adjust(ctx: Context, total: Double?): Double? = total?.let { max(0.0, it - meltToday(ctx)) }
}
