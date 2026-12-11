package cz.gramantik.meteowidget

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Hlídání zkušební služby Tuya IoT Core (vyprší a je třeba ji prodloužit). */
object IotExpiry {
    const val URL = "https://platform.tuya.com/cloud"
    private const val NOTIFY_ID = 7301
    private const val WARN_DAYS = 14

    fun isExpiredError(raw: String?): Boolean {
        val r = raw?.lowercase() ?: return false
        return "28841" in r || "expired" in r || "subscription" in r
    }

    /** Zbývající dny (null = datum není zadané). */
    fun daysLeft(p: Prefs): Long? = p.iotUntil?.let { ChronoUnit.DAYS.between(LocalDate.now(), it) }

    private fun fmt(d: LocalDate) = "${d.dayOfMonth}.${d.monthValue}.${d.year}"

    /** Text upozornění pro obrazovku (null = zatím není potřeba). */
    fun warning(p: Prefs): String? {
        val d = daysLeft(p) ?: return null
        if (d < 0 || d > WARN_DAYS) return null
        return "⌛ Služba Tuya IoT Core vyprší za $d ${dni(d)} (${fmt(p.iotUntil!!)}) – klepni pro návod"
    }

    private fun dni(d: Long) = when (d) { 1L -> "den"; in 2..4 -> "dny"; else -> "dní" }

    /** Po stažení dat: hlídá blížící se konec a pozná schválené prodloužení. */
    fun afterFetch(ctx: Context, p: Prefs, ok: Boolean, error: String?) {
        val sp = ctx.getSharedPreferences("meteo", Context.MODE_PRIVATE)
        if (!ok) {
            if (isExpiredError(error)) sp.edit().putBoolean("iotWasExpired", true).apply()
            return
        }
        if (sp.getBoolean("iotWasExpired", false)) {
            // služba zase běží -> prodloužení bylo schváleno (Tuya dává 6 měsíců)
            sp.edit().putBoolean("iotWasExpired", false).apply()
            val until = p.iotUntil
            if (until == null || until.isBefore(LocalDate.now().plusDays(30))) p.iotUntil = LocalDate.now().plusMonths(6)
        }
        val d = daysLeft(p) ?: return
        if (d in 0..WARN_DAYS.toLong()) {
            val now = System.currentTimeMillis()
            if (now - sp.getLong("nLast_iot", 0) > 3 * 86_400_000L) {
                sp.edit().putLong("nLast_iot", now).apply()
                Notify.post(ctx, NOTIFY_ID, "Tuya IoT Core brzy vyprší",
                    "Za $d ${dni(d)} přestane fungovat stahování dat ze stanice. Prodluž zkušební dobu na platform.tuya.com: Cloud → projekt → Service API → IoT Core → View Details → Extend Trial Period.")
            }
        }
    }

    /** Návod k prodloužení s tlačítkem na web Tuya. */
    fun showHelp(a: Activity) {
        AlertDialog.Builder(a)
            .setTitle("Prodloužení Tuya IoT Core")
            .setMessage(
                "Tuya dává službu IoT Core zdarma na zkoušku a po vypršení přestane posílat data ze stanice. Prodloužení je zdarma:\n\n" +
                "1. Otevři platform.tuya.com (na telefonu v Chrome zapni ⋮ → Verze pro počítač).\n" +
                "2. Cloud → tvůj projekt → záložka Service API.\n" +
                "3. U IoT Core: View Details → Extend Trial Period.\n" +
                "4. Vyplň: 6 Months, Individual Developer, Less than 50, popis (např. Personal app for meteostation), jméno a e-mail a odešli.\n\n" +
                "Schválení trvá obvykle pár hodin až den. Pak stačí v aplikaci Obnovit – datum příští expirace si aplikace nastaví sama (6 měsíců), případně ho uprav v Nastavení."
            )
            .setPositiveButton("Otevřít Tuya") { _, _ ->
                try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(URL))) } catch (e: Exception) { }
            }
            .setNegativeButton("Zavřít", null)
            .show()
    }
}
