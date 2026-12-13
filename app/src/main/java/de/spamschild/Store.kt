package de.spamschild

import android.content.Context
import java.io.File

/** Lokale Ablage: mehrere Blocklisten (je Quelle eine Datei), Regeln, Einstellungen, Protokoll. */
class Store(ctx: Context) {

    private val prefs = ctx.getSharedPreferences("spamschild", Context.MODE_PRIVATE)
    private val listsDir = File(ctx.filesDir, "lists").apply { mkdirs() }
    private val logFile = File(ctx.filesDir, "log.txt")
    private val rangesFile = File(ctx.filesDir, "ranges.txt")

    data class LogEntry(val time: Long, val number: String, val reason: String)

    companion object {
        const val DEFAULT_PREFIXES = "0900,0137,032"

        /**
         * Ping-Anruf-Vorwahlen laut Preisansage-Anordnung der Bundesnetzagentur
         * (Stand der abgerufenen Liste) plus +870 (taucht in aktuellen BNetzA-Maßnahmen auf).
         * Achtung: +7 betrifft alle Anrufe aus Russland/Kasachstan.
         */
        val PING_PREFIXES = listOf(
            "+1767", "+211", "+212", "+213", "+216", "+221", "+223", "+224", "+225", "+229",
            "+231", "+232", "+235", "+236", "+237", "+240", "+241", "+242", "+245", "+247",
            "+248", "+249", "+252", "+255", "+256", "+257", "+261", "+263", "+265", "+269",
            "+297", "+355", "+374", "+375", "+381", "+382", "+387", "+389", "+501", "+509",
            "+592", "+593", "+674", "+675", "+676", "+678", "+685", "+691", "+7", "+870",
            "+881", "+882", "+883", "+994", "+960", "+967", "+973"
        )

        /** +49 / 0049 -> 0 ; andere internationale Nummern -> +Ländercode... */
        fun normalize(raw: String): String {
            var s = raw.filter { it.isDigit() || it == '+' }
            s = when {
                s.startsWith("0049") -> "0" + s.substring(4)
                s.startsWith("+49") -> "0" + s.substring(3)
                s.startsWith("00") -> "+" + s.substring(2)
                else -> s
            }
            return s
        }
    }

    // ---------- Listen ----------
    fun saveList(name: String, numbers: Collection<String>) {
        val clean = numbers.map { normalize(it) }.filter { it.length >= 5 }.toSet()
        File(listsDir, "$name.txt").writeText(clean.joinToString("\n"))
    }

    fun addToList(name: String, numbers: Collection<String>): Int {
        val f = File(listsDir, "$name.txt")
        val current = if (f.exists()) f.readLines().filter { it.isNotBlank() }.toMutableSet() else mutableSetOf()
        val before = current.size
        current.addAll(numbers.map { normalize(it) }.filter { it.length >= 5 })
        f.writeText(current.joinToString("\n"))
        return current.size - before
    }

    fun deleteList(name: String) { File(listsDir, "$name.txt").delete() }

    fun loadLists(): Map<String, Set<String>> =
        listsDir.listFiles()?.filter { it.extension == "txt" }
            ?.associate { f -> f.nameWithoutExtension to f.readLines().filter { it.isNotBlank() }.toSet() }
            ?: emptyMap()

    // ---------- Abgeleitete Nummernbereiche (Festnetz-Blöcke mit mehreren gelisteten Nummern) ----------
    fun saveRanges(r: Collection<String>) { rangesFile.writeText(r.joinToString("\n")) }

    fun loadRanges(): List<Pair<String, Int>> =
        if (!rangesFile.exists()) emptyList()
        else rangesFile.readLines().mapNotNull {
            val p = it.split("|")
            if (p.size == 2) p[1].toIntOrNull()?.let { l -> p[0] to l } else null
        }

    // ---------- Einstellungen ----------
    var pingEnabled: Boolean
        get() = prefs.getBoolean("ping", false)
        set(v) { prefs.edit().putBoolean("ping", v).apply() }

    fun getPrefixes(): List<String> =
        (prefs.getString("prefixes", DEFAULT_PREFIXES) ?: "")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun setPrefixes(csv: String) { prefs.edit().putString("prefixes", csv).apply() }

    fun getCustomUrls(): List<String> =
        (prefs.getString("urls", "") ?: "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    fun setCustomUrls(urls: List<String>) { prefs.edit().putString("urls", urls.joinToString("\n")).apply() }

    fun setLastUpdate(status: String) {
        prefs.edit().putLong("lastUpdate", System.currentTimeMillis()).putString("lastStatus", status).apply()
    }
    fun lastUpdate(): Long = prefs.getLong("lastUpdate", 0L)
    fun lastStatus(): String = prefs.getString("lastStatus", "") ?: ""

    // ---------- Entscheidung: null = durchlassen, sonst Grund ----------
    fun checkNumber(raw: String): String? {
        val n = normalize(raw)
        if (n.isEmpty()) return null
        for ((name, set) in loadLists()) if (n in set) return "Liste: $name"
        if (loadRanges().any { (p, l) -> n.length == l && n.startsWith(p) }) return "Nummernbereich (abgeleitet)"
        if (pingEnabled && PING_PREFIXES.any { n.startsWith(it) }) return "Ping-Anruf-Schutz"
        if (getPrefixes().any { n.startsWith(it) }) return "Regel (Vorwahl)"
        return null
    }

    // ---------- Protokoll ----------
    fun log(number: String, reason: String) {
        logFile.appendText("${System.currentTimeMillis()}|$number|$reason\n")
    }

    fun loadLog(): List<LogEntry> {
        if (!logFile.exists()) return emptyList()
        return logFile.readLines().mapNotNull {
            val p = it.split("|")
            if (p.size == 3) p[0].toLongOrNull()?.let { t -> LogEntry(t, p[1], p[2]) } else null
        }
    }

    fun clearLog() { logFile.delete() }
}
