package de.spamschild

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var px: Px
    private lateinit var store: Store
    private lateinit var header: LinearLayout
    private lateinit var tabsRow: LinearLayout
    private lateinit var content: LinearLayout

    private var tab = 0      // 0 Anrufe, 1 Quellen, 2 Optionen
    private var filter = 0   // 0 alle, 1 unsicher, 2 geblockt

    private val REQ_ROLE = 1
    private val REQ_IMPORT = 2
    private val REQ_NOTIF = 3
    private val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        px = Px(this)
        store = Store(this)
        window.statusBarColor = Px.BG
        window.navigationBarColor = Px.BG
        UpdateJobService.ensureScheduled(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Px.BG)
        root.setPadding(px.dp(12), px.dp(12), px.dp(12), px.dp(8))

        header = LinearLayout(this)
        header.orientation = LinearLayout.VERTICAL
        tabsRow = LinearLayout(this)
        tabsRow.orientation = LinearLayout.HORIZONTAL
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.addView(content)

        root.addView(header)
        root.addView(tabsRow, px.lp(8))
        root.addView(scroll, LinearLayout.LayoutParams(Px.MATCH, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ------------------------------------------------------------------ Rahmen

    private fun refresh() {
        val rm = getSystemService(RoleManager::class.java)
        val active = rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)

        header.removeAllViews()
        header.addView(px.label("SPAMSCHILD", 16f, Px.GREEN))
        header.addView(
            px.label(if (active) "SCHUTZ: AKTIV" else "SCHUTZ: AUS", 9f, if (active) Px.GREEN else Px.RED)
        )
        if (!active) {
            header.addView(px.button("ALS ANRUFFILTER AKTIVIEREN", Px.RED, true) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), REQ_ROLE)
            }, px.lp(6))
        }

        tabsRow.removeAllViews()
        val names = arrayOf("ANRUFE", "QUELLEN", "OPTIONEN")
        names.forEachIndexed { i, n ->
            val lp = LinearLayout.LayoutParams(0, Px.WRAP, 1f)
            lp.marginEnd = px.dp(4)
            tabsRow.addView(px.button(n, Px.CYAN, tab == i) { tab = i; refresh() }, lp)
        }

        content.removeAllViews()
        when (tab) {
            0 -> callsTab()
            1 -> sourcesTab()
            else -> optionsTab()
        }
    }

    // ------------------------------------------------------------------ Tab: Anrufe

    private fun callsTab() {
        val calls = store.loadCalls().reversed()
        val nb = calls.count { it.verdict == Verdict.BLOCK }
        val nu = calls.count { it.verdict == Verdict.UNSURE }
        val no = calls.count { it.verdict == Verdict.OK }

        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.addView(statCard(nb, "GEBLOCKT", Px.RED), statLp())
        stats.addView(statCard(nu, "UNSICHER", Px.AMBER), statLp())
        stats.addView(statCard(no, "OK", Px.GREEN), statLp())
        content.addView(stats, px.lp(10))

        val fr = LinearLayout(this)
        fr.orientation = LinearLayout.HORIZONTAL
        val fnames = arrayOf("ALLE", "UNSICHER", "GEBLOCKT")
        fnames.forEachIndexed { i, n ->
            val lp = LinearLayout.LayoutParams(0, Px.WRAP, 1f)
            lp.marginEnd = px.dp(4)
            fr.addView(px.button(n, Px.AMBER, filter == i) { filter = i; refresh() }, lp)
        }
        content.addView(fr, px.lp(10))

        val shown = calls.filter {
            when (filter) {
                1 -> it.verdict == Verdict.UNSURE
                2 -> it.verdict == Verdict.BLOCK
                else -> true
            }
        }.take(150)

        if (shown.isEmpty()) {
            content.addView(
                px.label("NOCH NICHTS DA. SOBALD JEMAND ANRUFT, DER NICHT IN DEINEN KONTAKTEN STEHT, ERSCHEINT ER HIER.", 8f, Px.DIM),
                px.lp(14)
            )
            return
        }

        for (e in shown) {
            val color = when (e.verdict) {
                Verdict.BLOCK -> Px.RED
                Verdict.UNSURE -> Px.AMBER
                Verdict.OK -> Px.GREEN
            }
            val tag = when (e.verdict) {
                Verdict.BLOCK -> "[GEBLOCKT]"
                Verdict.UNSURE -> "[UNSICHER]"
                Verdict.OK -> "[OK]"
            }
            val card = px.card(color)
            card.addView(px.label(tag, 8f, color))
            card.addView(px.label(if (e.number.isEmpty()) "UNBEKANNT" else e.number, 10f, Px.TEXT))
            card.addView(px.label("${fmt.format(Date(e.time))}  ${e.reason}", 7f, Px.DIM))
            card.setOnClickListener { callDialog(e) }
            content.addView(card, px.lp(8))
        }

        content.addView(px.button("ANRUFLISTE LEEREN", Px.DIM) {
            store.clearCalls(); refresh()
        }, px.lp(14))
    }

    private fun statLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, Px.WRAP, 1f)
        lp.marginEnd = px.dp(4)
        return lp
    }

    private fun statCard(count: Int, name: String, color: Int): LinearLayout {
        val c = px.card(color)
        c.gravity = Gravity.CENTER_HORIZONTAL
        c.addView(px.label(count.toString(), 14f, color))
        c.addView(px.label(name, 7f, Px.DIM))
        return c
    }

    private fun forWeb(n: String): String = if (n.startsWith("+")) "00" + n.substring(1) else n

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            toast("Kein Browser gefunden")
        }
    }

    private fun searchUrl(number: String, site: String): String =
        "https://duckduckgo.com/?q=" + Uri.encode("$number site:$site")

    private fun callDialog(e: Store.CallEntry) {
        val n = e.number
        if (n.isEmpty()) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Unterdrückte Nummer")
                .setMessage("Von diesem Anruf ist keine Nummer bekannt. Du kannst unter OPTIONEN einstellen, solche Anrufe zu blockieren.")
                .setPositiveButton("OK", null).show()
            return
        }
        val web = forWeb(n)
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        if (e.verdict != Verdict.BLOCK) {
            items += "Sperren"
            actions += { store.blockNumber(n); toast("Gesperrt"); refresh() }
        }
        if (e.verdict != Verdict.OK) {
            items += "Als sicher markieren"
            actions += { store.markSafe(n); toast("Als sicher markiert"); refresh() }
        }
        items += "Bei tellows.de ansehen"
        actions += { openUrl("https://www.tellows.de/num/$web") }
        items += "Bei wemgehoert.de suchen"
        actions += { openUrl(searchUrl(web, "wemgehoert.de")) }
        items += "Bei werruft.info suchen"
        actions += { openUrl(searchUrl(web, "werruft.info")) }
        items += "Bei Clever Dialer suchen"
        actions += { openUrl(searchUrl(web, "cleverdialer.de")) }

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(n)
            .setItems(items.toTypedArray()) { _, i -> actions[i]() }
            .show()
    }

    // ------------------------------------------------------------------ Tab: Quellen

    private fun sourcesTab() {
        val lists = store.loadLists()

        val c = px.card(Px.GREEN)
        c.addView(px.label("BLOCKLISTEN", 10f, Px.GREEN))
        c.addView(px.label("${lists.values.sumOf { it.size }} NUMMERN AUS ${lists.size} QUELLEN", 8f))
        lists.forEach { (name, set) -> c.addView(px.label("> ${name.uppercase()}: ${set.size}", 8f, Px.DIM)) }
        c.addView(px.label("> ABGELEITETE BEREICHE: ${store.loadRanges().size}", 8f, Px.DIM))
        val lu = store.lastUpdate()
        c.addView(
            px.label(
                if (lu == 0L) "NOCH NIE AKTUALISIERT." else "STAND: ${fmt.format(Date(lu))}\n${store.lastStatus()}",
                7f, Px.DIM
            )
        )
        content.addView(c, px.lp(10))

        content.addView(px.button("JETZT AKTUALISIEREN", Px.GREEN, true) {
            toast("Aktualisiere ...")
            Thread {
                val r = Updater.run(applicationContext)
                runOnUiThread { toast(r); refresh() }
            }.start()
        }, px.lp(10))

        // eigene Quellen
        content.addView(px.label("EIGENE QUELLEN (HTTPS-LINK ZU TEXT/CSV)", 8f, Px.CYAN), px.lp(16))
        content.addView(
            px.label("Z. B. DEIN TELLOWS-SCORELIST-LINK, WENN DU EINE LIZENZ HAST.", 7f, Px.DIM)
        )
        store.getCustomUrls().forEach { url ->
            val uc = px.card(Px.CYAN)
            uc.addView(px.label(url, 7f))
            uc.addView(px.button("ENTFERNEN", Px.RED) {
                store.setCustomUrls(store.getCustomUrls() - url); refresh()
            }, px.lp(6))
            content.addView(uc, px.lp(6))
        }
        val urlEdit = px.input("https://...")
        urlEdit.inputType = InputType.TYPE_TEXT_VARIATION_URI
        content.addView(urlEdit, px.lp(8))
        content.addView(px.button("QUELLE HINZUFÜGEN", Px.CYAN) {
            val u = urlEdit.text.toString().trim()
            if (u.startsWith("https://")) {
                store.setCustomUrls(store.getCustomUrls() + u); refresh()
            } else toast("Nur https:// erlaubt")
        }, px.lp(6))

        // manuell + import
        content.addView(px.label("NUMMER MANUELL SPERREN", 8f, Px.CYAN), px.lp(16))
        val numEdit = px.input("0123 456789")
        numEdit.inputType = InputType.TYPE_CLASS_PHONE
        content.addView(numEdit, px.lp(6))
        content.addView(px.button("SPERREN", Px.RED) {
            val n = numEdit.text.toString()
            if (n.isNotBlank()) { store.blockNumber(n); toast("Gesperrt"); refresh() }
        }, px.lp(6))
        content.addView(px.button("LISTE AUS DATEI IMPORTIEREN", Px.CYAN) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, REQ_IMPORT)
        }, px.lp(10))
    }

    // ------------------------------------------------------------------ Tab: Optionen

    private fun toggle(label: String, on: Boolean, desc: String, set: (Boolean) -> Unit) {
        content.addView(
            px.button(if (on) "[X] $label" else "[ ] $label", if (on) Px.GREEN else Px.DIM) {
                set(!on); refresh()
            }, px.lp(10)
        )
        content.addView(px.label(desc, 7f, Px.DIM))
    }

    private fun optionsTab() {
        content.addView(px.label("LISTEN-UPDATE", 10f, Px.CYAN), px.lp(12))
        content.addView(px.button("MODUS: " + Store.MODE_LABELS[store.updateMode], Px.CYAN, true) {
            store.updateMode = (store.updateMode + 1) % Store.MODE_LABELS.size
            UpdateJobService.reschedule(this)
            if (store.updateMode == 1 && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
            refresh()
        }, px.lp(8))
        if (store.updateMode != 2) {
            content.addView(px.button("INTERVALL: " + Store.INTERVAL_LABELS[store.intervalIdx], Px.CYAN) {
                store.intervalIdx = (store.intervalIdx + 1) % Store.INTERVAL_LABELS.size
                UpdateJobService.reschedule(this)
                refresh()
            }, px.lp(8))
        }
        val modeDesc = when (store.updateMode) {
            0 -> "DIE APP LÄDT DIE LISTEN IM HINTERGRUND SELBST. ANDROID KANN DIE ZEIT LEICHT VERSCHIEBEN."
            1 -> "DU BEKOMMST EINE BENACHRICHTIGUNG. TIPPEN ÖFFNET DIE APP, DORT AKTUALISIERST DU UNTER QUELLEN."
            else -> "KEIN AUTOMATISCHES UPDATE. NUR PER KNOPF UNTER QUELLEN."
        }
        content.addView(px.label(modeDesc, 7f, Px.DIM))

        content.addView(px.label("SCHUTZ", 10f, Px.CYAN), px.lp(18))
        toggle(
            "PING-ANRUF-SCHUTZ", store.pingEnabled,
            "BLOCKT LÄNDER MIT HÄUFIGEN PING-ANRUFEN (Z. B. ALBANIEN, SERBIEN, WEISSRUSSLAND, RUSSLAND). ACHTUNG: AUCH ECHTE ANRUFER VON DORT."
        ) { store.pingEnabled = it }
        toggle(
            "UNSICHERE STUMMSCHALTEN", store.silenceUnsure,
            "UNSICHERE ANRUFE KLINGELN NICHT, STEHEN ABER IN DER ANRUFLISTE."
        ) { store.silenceUnsure = it }
        toggle(
            "UNTERDRÜCKTE BLOCKEN", store.blockHidden,
            "ANRUFE OHNE RUFNUMMER WERDEN ABGEWIESEN."
        ) { store.blockHidden = it }

        content.addView(px.label("VORWAHL-REGELN (KOMMAGETRENNT)", 8f, Px.CYAN), px.lp(18))
        val prefixEdit = px.input("0900,0137,032", store.getPrefixes().joinToString(","))
        content.addView(prefixEdit, px.lp(6))
        content.addView(px.button("REGELN SPEICHERN", Px.GREEN) {
            store.setPrefixes(prefixEdit.text.toString()); toast("Gespeichert")
        }, px.lp(6))
    }

    // ------------------------------------------------------------------ Ergebnisse

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                try {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                    val numbers = Regex("""\+?\d[\d\s/\-()]{4,}\d""").findAll(text).map { it.value }.toList()
                    toast("${store.addToList("Import", numbers)} neue Nummern importiert")
                } catch (e: Exception) {
                    toast("Import fehlgeschlagen: ${e.message}")
                }
            }
        }
        refresh()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
