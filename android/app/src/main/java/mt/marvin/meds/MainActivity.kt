package mt.marvin.meds

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : Activity() {
    companion object { var visible: MainActivity? = null }

    private enum class Page { HOME, LIST, FORM }

    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var page = Page.HOME
    private var today = LocalDate.now()
    private var day = today
    private var month = YearMonth.from(today)
    private val book get() = Store.book(this)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        body = Ui.col(this).apply { setPadding(dp(16), dp(12), dp(16), dp(32)) }
        scroll = ScrollView(this).apply { isFillViewport = true; addView(body) }
        setContentView(scroll)
        Reminders.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        visible = this
        val now = LocalDate.now()
        if (now != today) { today = now; day = now; month = YearMonth.from(now) }
        draw()
        Reminders.tidy(this)
    }

    override fun onPause() { visible = null; super.onPause() }

    /** Opened from a reminder: show today. */
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (page == Page.FORM) return
        page = Page.HOME; day = today; month = YearMonth.from(today)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = when (page) {
        Page.HOME -> @Suppress("DEPRECATION") super.onBackPressed()
        Page.LIST -> go(Page.HOME)
        Page.FORM -> go(if (book.meds.isEmpty()) Page.HOME else Page.LIST)
    }

    private fun go(p: Page) {
        page = p
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(body.windowToken, 0)
        draw()
        scroll.scrollTo(0, 0)
    }

    private fun changed() { Store.save(this); Reminders.tidy(this); draw() }

    fun draw() {
        if (page == Page.FORM) return // built once, so typing is never lost
        body.removeAllViews()
        if (page == Page.LIST) list() else home()
    }

    // ---- Calendar and checklist

    private fun home() {
        val c = this
        body.addView(Ui.row(c).apply {
            addView(Ui.title(c, "Meds", 34f), Ui.lp(0, WRAP, 1f))
            if (book.meds.isNotEmpty()) {
                addView(Ui.button(c, "Today") { day = today; month = YearMonth.from(today); draw() }, Ui.lp(WRAP, WRAP, end = dp(6)))
                addView(Ui.button(c, "Edit list", true) { go(Page.LIST) })
            }
        })
        if (book.meds.isEmpty()) {
            body.addView(Ui.card(c).apply {
                addView(Ui.title(c, "Start your list", 25f))
                addView(Ui.text(c, "Add each vitamin, inhaler or medicine once. It stays on this phone."), Ui.lp(top = dp(8)))
                addView(Ui.button(c, "Add the first one", true) { form(null) }, Ui.lp(top = dp(16)))
            }, Ui.lp(top = dp(14)))
            return
        }
        body.addView(calendar(), Ui.lp(top = dp(14)))
        body.addView(checklist(), Ui.lp(top = dp(12)))
    }

    private fun monthName(m: java.time.Month, s: TextStyle = TextStyle.FULL) = m.getDisplayName(s, Locale.ENGLISH)

    private fun calendar() = Ui.card(this).apply {
        val c = context
        val canNext = month < YearMonth.from(today)
        fun arrow(s: String, d: String, on: Boolean, by: Long) = Ui.button(c, s) { month = month.plusMonths(by); draw() }.apply {
            contentDescription = d; background = null; textSize = 24f; isEnabled = on; alpha = if (on) 1f else .3f
        }
        addView(Ui.row(c).apply {
            addView(arrow("‹", "Previous month", true, -1), Ui.lp(dp(48), dp(48)))
            addView(Ui.title(c, monthName(month.month) + " " + month.year, 24f).apply { gravity = Gravity.CENTER }, Ui.lp(0, WRAP, 1f))
            addView(arrow("›", "Next month", canNext, 1), Ui.lp(dp(48), dp(48)))
        })
        addView(Ui.row(c).apply {
            for (d in java.time.DayOfWeek.values()) addView(Ui.text(c, d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), 13f, R.color.muted)
                .apply { gravity = Gravity.CENTER; maxLines = 1 }, Ui.lp(0, WRAP, 1f))
        }, Ui.lp(top = dp(6)))
        val pad = month.atDay(1).dayOfWeek.value - 1
        for (w in 0..(pad + month.lengthOfMonth() - 1) / 7) addView(Ui.row(c).apply {
            for (i in 0..6) {
                val n = w * 7 + i - pad + 1
                if (n !in 1..month.lengthOfMonth()) { addView(View(c), Ui.lp(0, dp(48), 1f)); continue }
                val d = month.atDay(n)
                val (a, b) = book.score(d)
                val st = if (d > today) DayView.State.FUTURE else if (d == today) DayView.State.TODAY else DayView.State.NORMAL
                addView(DayView(c, n, a, b, st, d == day).apply {
                    contentDescription = "$n ${monthName(month.month)}" + if (d > today) "" else if (b == 0) ", nothing due" else ", $a of $b taken"
                    if (d <= today) setOnClickListener { this@MainActivity.day = d; draw() }
                }, Ui.lp(0, WRAP, 1f))
            }
        })
    }

    private fun checklist() = Ui.card(this).apply {
        val c = context
        val (a, b) = book.score(day)
        addView(Ui.row(c).apply {
            val name = if (day == today) "Today" else day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) +
                " ${day.dayOfMonth} " + monthName(day.month, TextStyle.SHORT)
            addView(Ui.title(c, name, 25f), Ui.lp(0, WRAP, 1f))
            if (b > 0) addView(Ui.text(c, "$a of $b taken"))
        })
        val due = book.due(day)
        for (s in SLOTS) {
            val l = due.filter { it.slot == s }
            if (l.isEmpty()) continue
            addView(Ui.label(c, s))
            for (x in l) {
                val at = book.tickedAt(day, x)
                val sub = listOf(x.med.dose, if (at == null) "" else if (at.isEmpty()) "taken" else "taken $at").filter { it.isNotEmpty() }.joinToString(", ")
                addView(Ui.row(c).apply {
                    minimumHeight = dp(60)
                    addView(TickView(c, at != null), Ui.lp(dp(32), dp(32), end = dp(14)))
                    addView(Ui.twoLines(c, x.med.name, sub), Ui.lp(0, WRAP, 1f))
                    asCheckBox(at != null)
                    setOnClickListener { book.tick(day, x, at == null, LocalDateTime.now()); changed() }
                })
            }
        }
        if (a < b) addView(Ui.button(c, "Tick everything", true) {
            book.due(day).forEach { book.tick(day, it, true, LocalDateTime.now()) }; changed()
        }, Ui.lp(top = dp(12)))
        val need = book.asNeeded(day)
        if (need.isNotEmpty()) addView(Ui.label(c, "When needed"))
        for (m in need) addView(Ui.row(c).apply {
            minimumHeight = dp(60)
            val l = book.doses(day, m.id)
            val last = l.lastOrNull { it.isNotEmpty() }
            addView(Ui.twoLines(c, m.name, if (l.isEmpty()) "None logged" else if (last == null) "Logged" else "Last at $last"), Ui.lp(0, WRAP, 1f))
            addView(Ui.button(c, "−") { book.removeDose(day, m.id); changed() }.apply { contentDescription = "Remove one ${m.name}" }, Ui.lp(dp(48), dp(48)))
            addView(Ui.title(c, "${l.size}", 28f).apply { gravity = Gravity.CENTER; minWidth = dp(44) }, Ui.lp(WRAP))
            addView(Ui.button(c, "+", true) { book.addDose(day, m.id, LocalDateTime.now()); changed() }.apply { contentDescription = "Add one ${m.name}" }, Ui.lp(dp(48), dp(48)))
        })
        if (due.isEmpty() && need.isEmpty()) addView(Ui.text(c, "Nothing due on this day."), Ui.lp(top = dp(12)))
    }

    // ---- List, reminders and updates

    private fun back(title: String, click: () -> Unit) = Ui.row(this).apply {
        addView(Ui.title(context, title, 30f), Ui.lp(0, WRAP, 1f))
        addView(Ui.button(context, "Back", click = click))
    }

    private fun time(t: LocalTime) = "%02d:%02d".format(Locale.ROOT, t.hour, t.minute)

    private fun list() {
        val c = this
        val now = book.meds.filter { it.to == null }
        body.addView(back("Your list") { go(Page.HOME) })
        body.addView(Ui.card(c).apply {
            for (m in now) addView(Ui.row(c).apply {
                minimumHeight = dp(60)
                val sub = (if (m.slots.isEmpty()) "When needed" else m.slots.joinToString(" and ").lowercase().replaceFirstChar { it.uppercase() }) +
                    if (m.slots.isEmpty()) "" else if (m.every > 1) ", every other day, next " + (if (m.fallsOn(today)) "today" else "tomorrow") else if (m.days.size == 7) "" else ", " + m.days.joinToString(" ") { dayName(it) }
                addView(Ui.twoLines(c, m.name, sub), Ui.lp(0, WRAP, 1f))
                addView(Ui.button(c, "Edit") { form(m) }.apply { contentDescription = "Edit ${m.name}" })
            })
            addView(Ui.button(c, "Add one", true) { form(null) }, Ui.lp(top = dp(10)))
        }, Ui.lp(top = dp(14)))

        body.addView(Ui.card(c).apply {
            val b = book
            addView(Ui.row(c).apply {
                addView(Ui.title(c, "Reminders", 25f), Ui.lp(0, WRAP, 1f))
                addView(Ui.button(c, if (b.remind) "On" else "Off", b.remind) {
                    b.remind = !b.remind; Reminders.schedule(c); changed(); if (b.remind) askNotify(true)
                }.apply { contentDescription = if (b.remind) "Reminders on" else "Reminders off" })
            })
            addView(Ui.text(c, "You only get one if something isn't ticked by then.", 14f, R.color.muted), Ui.lp(top = dp(6)))
            if (b.remind) {
                val used = now.flatMap { it.slots }.toSet()
                for (s in SLOTS.filter { it in used }) addView(Ui.row(c).apply {
                    minimumHeight = dp(56)
                    addView(Ui.text(c, s), Ui.lp(0, WRAP, 1f))
                    val t = b.times.getValue(s)
                    addView(Ui.button(c, time(t)) {
                        TimePickerDialog(c, { _, h, m -> b.times[s] = LocalTime.of(h, m); Reminders.schedule(c); changed() },
                            t.hour, t.minute, DateFormat.is24HourFormat(c)).show()
                    }.apply { contentDescription = "$s reminder at ${time(t)}, change" })
                })
                if (!Reminders.nm(c).areNotificationsEnabled()) addView(Ui.button(c, "Allow notifications", true) { askNotify(true) }, Ui.lp(top = dp(8)))
            }
        }, Ui.lp(top = dp(12)))

        body.addView(Ui.card(c).apply {
            addView(Ui.title(c, "App", 25f))
            val status = Ui.text(c, "Build ${Updater.current(c)}", 14f, R.color.muted)
            addView(status, Ui.lp(top = dp(6)))
            lateinit var b: TextView
            b = Ui.button(c, "Check for update") { checkUpdate(status, b) }
            addView(b, Ui.lp(top = dp(10)))
        }, Ui.lp(top = dp(12)))
    }

    private fun checkUpdate(status: TextView, b: TextView) {
        b.isEnabled = false
        status.text = "Checking…"
        Thread {
            val n = Updater.latest()
            runOnUiThread {
                b.isEnabled = true
                val mine = Updater.current(this)
                when {
                    n == null -> status.text = "Couldn't check. Are you online?"
                    n <= mine -> status.text = "Build $mine is the newest."
                    else -> {
                        status.text = "Build $n is ready."
                        b.text = "Update now"
                        Ui.style(b, true)
                        b.setOnClickListener { update(status, b) }
                    }
                }
            }
        }.start()
    }

    private fun update(status: TextView, b: TextView) {
        if (!packageManager.canRequestPackageInstalls()) {
            Ui.toast(this, "Allow Meds to install its own updates, then come back.")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        b.isEnabled = false
        status.text = "Downloading…"
        Thread {
            val err = try { Updater.install(this); null } catch (e: Exception) { e.message ?: "unknown problem" }
            runOnUiThread { b.isEnabled = true; status.text = if (err == null) "Installing…" else "Update failed: $err" }
        }.start()
    }

    private fun askNotify(evenIfRefused: Boolean) {
        if (Reminders.nm(this).areNotificationsEnabled()) return
        val asked = getPreferences(MODE_PRIVATE)
        val canAsk = Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!asked.getBoolean("asked", false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        if (canAsk) {
            asked.edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else if (evenIfRefused) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    // ---- Add or edit one item

    private fun dayName(n: Int) = java.time.DayOfWeek.of(n).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

    private fun input(value: String, caps: Boolean) = EditText(this).apply {
        setText(value)
        textSize = 16f
        setTextColor(getColor(R.color.fg))
        background = Ui.shape(context, R.color.bg, 14, R.color.line)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        inputType = InputType.TYPE_CLASS_TEXT or if (caps) InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else 0
        // Keep what is typed out of the keyboard's learned words.
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    /** Wrapping rows of toggle buttons. */
    private fun chips(names: List<String>, perRow: Int, isOn: (Int) -> Boolean, tap: (Int) -> Unit) = Ui.col(this).apply {
        val all = mutableListOf<TextView>()
        fun paint() = all.forEachIndexed { i, t -> Ui.style(t, isOn(i)); t.isSelected = isOn(i) }
        names.indices.chunked(perRow).forEach { r ->
            addView(Ui.row(context).apply {
                for (i in r) all += Ui.button(context, names[i]) { tap(i); paint() }.also {
                    it.setPadding(dp(4), 0, dp(4), 0); it.textSize = 15f
                    addView(it, Ui.lp(0, WRAP, 1f, end = dp(6)))
                }
                repeat(perRow - r.size) { addView(View(context), Ui.lp(0, 1, 1f, end = dp(6))) }
            }, Ui.lp(top = dp(6)))
        }
        paint()
    }

    private fun form(m: Med?) {
        go(Page.FORM)
        body.removeAllViews()
        val c = this
        val slots = (m?.slots ?: listOf("Morning")).toMutableSet()
        var needed = m != null && m.slots.isEmpty()
        val days = m?.days.orEmpty().filter { m!!.days.size < 7 }.toMutableSet()
        var often = if (m == null) 0 else if (m.every > 1) 1 else if (m.days.size < 7) 2 else 0
        var first = if (m == null || m.every == 1 || m.fallsOn(today)) 0 else 1
        val name = input(m?.name ?: "", true).apply { hint = "Name"; setHintTextColor(getColor(R.color.muted)) }
        val dose = input(m?.dose ?: "", false).apply { hint = "Amount"; setHintTextColor(getColor(R.color.muted)) }
        val err = Ui.text(c, "", 14f, R.color.red).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        fun flip(s: MutableSet<Int>, x: Int) { if (!s.remove(x)) s.add(x) }
        body.addView(back(if (m == null) "Add" else "Edit") { @Suppress("DEPRECATION") onBackPressed() })
        body.addView(Ui.card(c).apply {
            addView(name)
            addView(Ui.label(c, "Amount or note, if you want it shown"))
            addView(dose)
            val quick = listOf("1 tablet", "1 puff", "2 puffs")
            addView(chips(quick, 3, { false }) { dose.setText(quick[it]); dose.setSelection(dose.length()) }, Ui.lp(top = dp(2)))
            val meal = "with a meal"
            addView(Ui.button(c, "With a meal") {
                val t = dose.text.toString().trim()
                if (!t.contains(meal, true)) dose.setText(if (t.isEmpty()) "With a meal" else "$t, $meal")
                dose.setSelection(dose.length())
            }.apply { textSize = 15f }, Ui.lp(WRAP, WRAP, top = dp(6)))
            addView(Ui.label(c, "When"))
            val howOften = Ui.col(c)
            addView(chips(SLOTS + "When needed", 3, { if (it < SLOTS.size) SLOTS[it] in slots else needed }) {
                val s = SLOTS.getOrNull(it)
                needed = s == null
                // "Any time" and "When needed" stand alone; the times of day can be combined.
                if (s == null) slots.clear() else if (s == ANY) { slots.clear(); slots.add(s) } else {
                    slots.remove(ANY)
                    if (!slots.remove(s)) slots.add(s)
                }
                err.text = ""
                howOften.visibility = if (needed) View.GONE else View.VISIBLE
            })
            howOften.visibility = if (needed) View.GONE else View.VISIBLE
            howOften.addView(Ui.label(c, "How often"))
            val alternate = Ui.col(c).apply {
                addView(Ui.label(c, if (m != null && m.every > 1) "Next one" else "First one"))
                addView(chips(listOf("Today", "Tomorrow"), 2, { it == first }) { first = it })
            }
            val chosen = Ui.col(c).apply {
                addView(Ui.label(c, "Days"))
                addView(chips((1..7).map(::dayName), 4, { it + 1 in days }) { flip(days, it + 1) })
            }
            fun show() {
                alternate.visibility = if (often == 1) View.VISIBLE else View.GONE
                chosen.visibility = if (often == 2) View.VISIBLE else View.GONE
            }
            howOften.addView(chips(listOf("Every day", "Every other day", "Chosen days"), 2, { it == often }) { often = it; err.text = ""; show() })
            howOften.addView(alternate)
            howOften.addView(chosen)
            addView(howOften)
            show()
            addView(err, Ui.lp(top = dp(10)))
            addView(Ui.button(c, "Save", true) {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { err.text = "Give it a name first."; return@button }
                if (slots.isEmpty() && !needed) { err.text = "Choose when you take it."; return@button }
                if (needed) often = 0
                if (often == 2 && days.isEmpty()) { err.text = "Choose at least one day."; return@button }
                book.save(Med(m?.id ?: 0, n, dose.text.toString().trim(), SLOTS.filter { it in slots },
                    if (often == 2) days.sorted() else (1..7).toList(), today,
                    every = if (often == 1) 2 else 1, start = today.plusDays(if (often == 1) first.toLong() else 0)), today)
                saved()
            }, Ui.lp(top = dp(10)))
            if (m != null) addView(Ui.button(c, "Remove") {
                AlertDialog.Builder(c).setTitle("Remove ${m.name}?")
                    .setMessage("It stops from today. Earlier days keep their history.")
                    .setPositiveButton("Remove") { _, _ -> book.remove(m.id, today); saved() }
                    .setNegativeButton("Keep", null).show()
            }, Ui.lp(top = dp(8)))
        }, Ui.lp(top = dp(14)))
        if (m == null) {
            name.requestFocus()
            name.post { getSystemService(InputMethodManager::class.java).showSoftInput(name, 0) }
        }
    }

    private fun saved() {
        Store.save(this)
        Reminders.schedule(this)
        Reminders.tidy(this)
        go(if (book.meds.isEmpty()) Page.HOME else Page.LIST)
        if (book.remind && book.meds.any { it.to == null && it.slots.isNotEmpty() }) askNotify(false)
    }
}
