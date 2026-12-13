package de.spamschild

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var store: Store
    private val REQ_ROLE = 1
    private val REQ_IMPORT = 2
    private val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        UpdateJobService.schedule(this)
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        root.removeAllViews()
        val rm = getSystemService(RoleManager::class.java)
        val active = rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)

        text("SpamSchild", 26f, bold = true)
        text(if (active) "Status: aktiv – Anrufe werden geprüft" else "Status: NICHT aktiv", 16f)
        if (!active) {
            button("Als Anruffilter aktivieren") {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), REQ_ROLE)
            }
        }

        val log = store.loadLog()
        val lists = store.loadLists()
        text("\nBlockiert insgesamt: ${log.size}", 16f)

        // ---- Quellen & Update ----
        text("\nBlocklisten", 18f, bold = true)
        text("${lists.values.sumOf { it.size }} Nummern aus ${lists.size} Quellen", 14f)
        lists.forEach { (name, set) -> text("• $name: ${set.size}", 13f) }
        text("• Abgeleitete Nummernbereiche: ${store.loadRanges().size}", 13f)
        val lu = store.lastUpdate()
        text(
            if (lu == 0L) "Noch nie aktualisiert (läuft danach täglich automatisch)."
            else "Letztes Update: ${fmt.format(Date(lu))}\n${store.lastStatus()}", 13f
        )
        button("Jetzt aktualisieren") {
            toast("Aktualisiere …")
            Thread {
                val r = Updater.run(applicationContext)
                runOnUiThread { toast(r); refresh() }
            }.start()
        }

        // ---- Ping-Schutz ----
        text("\nPing-Anruf-Schutz", 18f, bold = true)
        text(
            "Blockiert Anrufe aus Ländern, die laut Bundesnetzagentur häufig für Ping-Anrufe genutzt werden " +
            "(u. a. Albanien, Serbien, Bosnien, Weißrussland, Russland/Kasachstan, viele afrikanische Staaten). " +
            "Achtung: Das blockiert auch echte Anrufer von dort, z. B. Verwandte.", 13f
        )
        root.addView(Switch(this).apply {
            text = "Ping-Anruf-Schutz aktiv"
            isChecked = store.pingEnabled
            setOnCheckedChangeListener { _, c -> store.pingEnabled = c }
        })

        // ---- Vorwahl-Regeln ----
        text("\nVorwahl-Regeln (kommagetrennt)", 18f, bold = true)
        val prefixEdit = EditText(this).apply { setText(store.getPrefixes().joinToString(",")) }
        root.addView(prefixEdit)
        button("Regeln speichern") {
            store.setPrefixes(prefixEdit.text.toString())
            toast("Gespeichert")
        }

        // ---- Eigene Quellen ----
        text("\nEigene Quellen (URL zu Textdatei/CSV)", 18f, bold = true)
        store.getCustomUrls().forEach { url ->
            text(url, 12f)
            button("Entfernen") {
                store.setCustomUrls(store.getCustomUrls() - url)
                refresh()
            }
        }
        val urlEdit = EditText(this).apply {
            hint = "https://…"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(urlEdit)
        button("Quelle hinzufügen") {
            val u = urlEdit.text.toString().trim()
            if (u.startsWith("https://")) {
                store.setCustomUrls(store.getCustomUrls() + u)
                refresh()
            } else toast("Nur https:// erlaubt")
        }

        // ---- Manuell & Import ----
        text("\nNummer manuell sperren", 18f, bold = true)
        val numEdit = EditText(this).apply { inputType = InputType.TYPE_CLASS_PHONE }
        root.addView(numEdit)
        button("Sperren") {
            val n = numEdit.text.toString()
            if (n.isNotBlank()) {
                store.addToList("Manuell", listOf(n))
                toast("Gesperrt")
                refresh()
            }
        }
        button("Liste aus Datei importieren") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(i, REQ_IMPORT)
        }

        // ---- Protokoll ----
        text("\nZuletzt blockiert", 18f, bold = true)
        if (log.isEmpty()) {
            text("Noch nichts blockiert.", 14f)
        } else {
            log.groupBy { it.number }
                .map { (num, entries) -> Triple(num, entries.size, entries.maxByOrNull { it.time }!!) }
                .sortedByDescending { it.third.time }
                .take(50)
                .forEach { (num, count, last) ->
                    text("$num\n${count}× blockiert · zuletzt ${fmt.format(Date(last.time))} · ${last.reason}", 14f)
                }
            button("Protokoll leeren") { store.clearLog(); refresh() }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val content = contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                val numbers = Regex("""\+?\d[\d\s/\-()]{4,}\d""").findAll(content).map { it.value }.toList()
                val added = store.addToList("Import", numbers)
                toast("$added neue Nummern importiert")
            } catch (e: Exception) {
                toast("Import fehlgeschlagen: ${e.message}")
            }
        }
        refresh()
    }

    private fun text(s: String, size: Float, bold: Boolean = false) {
        root.addView(TextView(this).apply {
            text = s
            textSize = size
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, 8, 0, 8)
        })
    }

    private fun button(label: String, onClick: () -> Unit) {
        root.addView(Button(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
