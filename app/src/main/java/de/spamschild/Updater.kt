package de.spamschild

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

/** Lädt Nummernlisten aus öffentlichen Quellen und legt sie im Store ab. */
object Updater {

    /** Maßnahmenliste der Bundesnetzagentur (Abschaltungen/Verbote der letzten 6 Monate). */
    const val BNETZA_URL =
        "https://www.bundesnetzagentur.de/DE/Vportal/TK/Aerger/Aktuelles/Ma%C3%9Fnahmen/start_RM.html"

    private val OPTS = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)

    fun run(ctx: Context): String {
        val store = Store(ctx)
        val parts = mutableListOf<String>()

        try {
            val html = fetch(BNETZA_URL)
            val nums = parseBnetza(html)
            if (nums.isNotEmpty()) {
                store.saveList("Bundesnetzagentur", nums)
                // Neue Nummern aus bekannten Blöcken abfangen: Festnetz-Nummern, bei denen mindestens
                // 3 Nummern denselben Block (alle bis auf die letzten 3 Ziffern) teilen. Mobilnummern
                // (015/016/017) werden bewusst nicht gebündelt, weil sie einzeln an Privatleute gehen.
                val ranges = nums.filter {
                    it.length >= 10 && it.startsWith("0") && !it.startsWith("00") &&
                        !it.startsWith("015") && !it.startsWith("016") && !it.startsWith("017")
                }.groupBy { it.substring(0, it.length - 3) + "|" + it.length }
                    .filter { it.value.size >= 3 }.keys
                store.saveRanges(ranges)
                parts += "Bundesnetzagentur: ${nums.size}"
            } else {
                parts += "Bundesnetzagentur: keine Nummern gefunden (Seitenformat geändert?)"
            }
        } catch (e: Exception) {
            parts += "Bundesnetzagentur: Fehler (${e.message})"
        }

        store.getCustomUrls().forEachIndexed { i, url ->
            try {
                val text = fetch(url)
                val nums = Regex("""\+?\d[\d\s/\-()]{4,}\d""").findAll(text).map { it.value }.toList()
                store.saveList("Eigene Quelle ${i + 1}", nums)
                parts += "Quelle ${i + 1}: ${nums.size}"
            } catch (e: Exception) {
                parts += "Quelle ${i + 1}: Fehler (${e.message})"
            }
        }

        val status = parts.joinToString(" · ")
        store.setLastUpdate(status)
        return status
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "SpamSchild/1.0 (Android)")
        try {
            if (c.responseCode != 200) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally {
            c.disconnect()
        }
    }

    private fun stripTags(s: String) =
        s.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&#160;", " ")
            .replace(Regex("\\s+"), " ").trim()

    /** Spalten der Tabelle: Bescheid vom | Rufnummer | Kategorie | Maßnahme */
    fun parseBnetza(html: String): Set<String> {
        val out = mutableSetOf<String>()
        val rows = Regex("<tr[^>]*>(.*?)</tr>", OPTS).findAll(html)
        for (row in rows) {
            val cells = Regex("<t[dh][^>]*>(.*?)</t[dh]>", OPTS)
                .findAll(row.groupValues[1]).map { stripTags(it.groupValues[1]) }.toList()
            if (cells.size < 3) continue
            val category = cells[2]
            // Pop-up-Hotlines sind Nummern, die Betroffene anrufen – sie rufen nicht selbst an.
            if (category.contains("PopUp", ignoreCase = true)) continue
            out += extractNumbers(cells[1])
        }
        return out
    }

    /** Einzelne Nummern plus Bereiche wie "03020200-400 bis 499" oder "X-0 bis X-9". */
    fun extractNumbers(text: String): Set<String> {
        val out = mutableSetOf<String>()
        val range = Regex("""(\d{4,})-(\d+)\s+bis\s+(?:\d+-)?(\d+)""")
        val rest = range.replace(text) { m ->
            val base = m.groupValues[1]
            val a = m.groupValues[2]
            val from = a.toLongOrNull()
            val to = m.groupValues[3].toLongOrNull()
            if (from != null && to != null && to >= from && to - from <= 1000) {
                for (i in from..to) out.add(base + i.toString().padStart(a.length, '0'))
            }
            " "
        }
        Regex("""\d{6,}""").findAll(rest).forEach { out.add(it.value) }
        return out
    }
}
