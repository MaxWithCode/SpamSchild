package de.spamschild

import android.content.Context
import java.io.File

enum class Verdict { BLOCK, UNSURE, OK }

/** Lokale Ablage: Blocklisten, Regeln, Einstellungen, Anrufliste. */
class Store(ctx: Context) {

    private val prefs = ctx.getSharedPreferences("spamschild", Context.MODE_PRIVATE)
    private val listsDir = File(ctx.filesDir, "lists").apply { mkdirs() }
    private val callsFile = File(ctx.filesDir, "calls.txt")
    private val rangesFile = File(ctx.filesDir, "ranges.txt")
    private val whiteFile = File(ctx.filesDir, "whitelist.txt")

    data class CallEntry(val time: Long, val number: String, val verdict: Verdict, val reason: String)
    data class Result(val verdict: Verdict, val reason: String)

    companion object {
        const val DEFAULT_PREFIXES = "0900,0137,032"

        val INTERVAL_HOURS = intArrayOf(6, 12, 24, 72, 168)
        val INTERVAL_LABELS = arrayOf("6 STUNDEN", "12 STUNDEN", "1 TAG", "3 TAGE", "7 TAGE")
        val MODE_LABELS = arrayOf("AUTOMATISCH", "ERINNERUNG", "AUS")

        /** Ping-Anruf-Vorwahlen laut Preisansage-Anordnung der Bundesnetzagentur (+870 aus aktuellen Maßnahmen). */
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
            val s = raw.filter { it.isDigit() || it == '+' }
            return when {
                s.startsWith("0049") -> "0" + s.substring(4)
                s.startsWith("+49") -> "0" + s.substring(3)
                s.startsWith("00") -> "+" + s.substring(2)
                else -> s
            }
        }
    }

    // ---------- Blocklisten ----------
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

    fun loadLists(): Map<String, Set<String>> =
        listsDir.listFiles()?.filter { it.extension == "txt" }
            ?.associate { f -> f.nameWithoutExtension to f.readLines().filter { it.isNotBlank() }.toSet() }
            ?: emptyMap()

    // ---------- Abgeleitete Festnetz-Blöcke ----------
    fun saveRanges(r: Collection<String>) { rangesFile.writeText(r.joinToString("\n")) }

    fun loadRanges(): List<Pair<String, Int>> =
        if (!rangesFile.exists()) emptyList()
        else rangesFile.readLines().mapNotNull {
            val p = it.split("|")
            if (p.size == 2) p[1].toIntOrNull()?.let { l -> p[0] to l } else null
        }

    // ---------- Whitelist / manuelles Sperren ----------
    fun loadWhitelist(): Set<String> =
        if (whiteFile.exists()) whiteFile.readLines().filter { it.isNotBlank() }.toSet() else emptySet()

    fun markSafe(n: String) { whiteFile.writeText((loadWhitelist() + normalize(n)).joinToString("\n")) }

    fun blockNumber(n: String) {
        whiteFile.writeText((loadWhitelist() - normalize(n)).joinToString("\n"))
        addToList("Manuell", listOf(n))
    }

    // ---------- Einstellungen ----------
    var pingEnabled: Boolean
        get() = prefs.getBoolean("ping", false)
        set(v) { prefs.edit().putBoolean("ping", v).apply() }

    var silenceUnsure: Boolean
        get() = prefs.getBoolean("silenceUnsure", false)
        set(v) { prefs.edit().putBoolean("silenceUnsure", v).apply() }

    var blockHidden: Boolean
        get() = prefs.getBoolean("blockHidden", false)
        set(v) { prefs.edit().putBoolean("blockHidden", v).apply() }

    /** 0 = automatisch im Hintergrund, 1 = nur erinnern, 2 = aus */
    var updateMode: Int
        get() = prefs.getInt("updateMode", 0)
        set(v) { prefs.edit().putInt("updateMode", v).apply() }

    var intervalIdx: Int
        get() = prefs.getInt("intervalIdx", 2).coerceIn(0, INTERVAL_HOURS.size - 1)
        set(v) { prefs.edit().putInt("intervalIdx", v).apply() }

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

    // ---------- Bewertung eines Anrufs ----------
    fun evaluate(raw: String, verificationFailed: Boolean = false): Result {
        val n = normalize(raw)
        if (n.isEmpty()) {
            return if (blockHidden) Result(Verdict.BLOCK, "Nummer unterdrückt")
            else Result(Verdict.UNSURE, "Nummer unterdrückt")
        }
        if (n in loadWhitelist()) return Result(Verdict.OK, "Von dir als sicher markiert")

        val lists = loadLists()
        for ((name, set) in lists) {
            if (n in set) return Result(Verdict.BLOCK, "Liste: $name")
        }
        if (loadRanges().any { (p, l) -> n.length == l && n.startsWith(p) })
            return Result(Verdict.BLOCK, "Nummernbereich (abgeleitet)")
        if (pingEnabled && PING_PREFIXES.any { n.startsWith(it) })
            return Result(Verdict.BLOCK, "Ping-Anruf-Schutz")
        if (getPrefixes().any { n.startsWith(it) })
            return Result(Verdict.BLOCK, "Regel (Vorwahl)")

        // ---- nicht blockiert, aber auffällig ----
        if (verificationFailed) return Result(Verdict.UNSURE, "Netz meldet gefälschte Nummer")
        if (n.startsWith("+")) return Result(Verdict.UNSURE, "Auslandsnummer")
        if (n.length >= 8) {
            val p = n.substring(0, n.length - 4)
            val similar = lists.values.any { s -> s.any { it.length == n.length && it.startsWith(p) } }
            if (similar) return Result(Verdict.UNSURE, "Ähnlich zu gelisteten Nummern")
        }
        return Result(Verdict.OK, "Keine Auffälligkeit")
    }

    // ---------- Anrufliste ----------
    fun logCall(number: String, verdict: Verdict, reason: String) {
        callsFile.appendText("${System.currentTimeMillis()}|$number|${verdict.name}|$reason\n")
    }

    /** Chronologisch (älteste zuerst). */
    fun loadCalls(): List<CallEntry> {
        if (!callsFile.exists()) return emptyList()
        return callsFile.readLines().mapNotNull { line ->
            val p = line.split("|", limit = 4)
            if (p.size < 4) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val v = try { Verdict.valueOf(p[2]) } catch (e: Exception) { return@mapNotNull null }
            CallEntry(t, p[1], v, p[3])
        }
    }

    fun clearCalls() { callsFile.delete() }
}
