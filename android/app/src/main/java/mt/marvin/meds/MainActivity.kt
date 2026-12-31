package mt.marvin.meds

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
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
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle

class MainActivity : Activity() {
    companion object { var visible: MainActivity? = null }

    private enum class Page(val icon: Int = 0, val label: String = "") {
        TODAY(R.drawable.i_clock, "Today"), CALENDAR(R.drawable.i_cal, "Calendar"), NEXT(R.drawable.i_bell, "Coming up"),
        LIST(R.drawable.i_list, "List"), SETTINGS, FORM
    }

    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var nav: LinearLayout
    private lateinit var fab: View
    private var page = Page.TODAY
    private var backTo = Page.TODAY
    private var today = LocalDate.now()
    private var day = today
    private var month = YearMonth.from(today)
    private val book get() = Store.book(this)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val c = this
        body = Ui.col(c)
        scroll = ScrollView(c).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(body) }
        nav = Ui.row(c).apply {
            background = Ui.shape(c, R.color.card, 34)
            elevation = dp(8).toFloat()
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        fab = Ui.asButton(Ui.row(c)).apply {
            gravity = Gravity.CENTER
            background = Ui.shape(c, R.color.accent, 27)
            elevation = dp(6).toFloat()
            setPadding(dp(22), 0, dp(26), 0)
            addView(Ui.icon(c, R.drawable.i_plus, R.color.on_accent), Ui.lp(dp(24), dp(24), end = dp(8)))
            addView(Ui.text(c, "Add reminder", color = R.color.on_accent, weight = 600))
            setOnClickListener { form(null) }
        }
        setContentView(FrameLayout(c).apply {
            clipChildren = false
            addView(scroll)
            addView(fab, FrameLayout.LayoutParams(WRAP, dp(54), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(92) })
            addView(nav, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(16), 0, dp(16), dp(14)) })
        })
        // On tablets and sideways the page stays a readable column.
        scroll.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ -> widths(r - l) }
        // From Android 15 on, the page would otherwise run under the status bar, the buttons and the keyboard.
        if (applicationInfo.targetSdkVersion >= 35) findViewById<View>(android.R.id.content).setOnApplyWindowInsetsListener { v, i ->
            val e = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(e.left, e.top, e.right, e.bottom)
            WindowInsets.CONSUMED
        }
        Reminders.schedule(this)
    }

    private fun widths(w: Int) {
        val side = maxOf(dp(16), (w - dp(560)) / 2)
        val bottom = dp(if (page == Page.FORM || page == Page.SETTINGS) 40 else 170)
        if (body.paddingLeft != side || body.paddingBottom != bottom) body.post { body.setPadding(side, dp(14), side, bottom) }
        val m = maxOf(dp(16), (w - dp(420)) / 2)
        (nav.layoutParams as FrameLayout.LayoutParams).let { if (it.leftMargin != m) nav.post { it.leftMargin = m; it.rightMargin = m; nav.requestLayout() } }
    }

    override fun onResume() {
        super.onResume()
        visible = this
        val now = LocalDate.now()
        if (now != today) { today = now; day = now; month = YearMonth.from(now) }
        draw()
        Reminders.tidy(this)
        Reminders.schedule(this) // picks up "on time" once it has been allowed
    }

    override fun onPause() { visible = null; super.onPause() }

    /** Opened from a reminder: show today. */
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (page == Page.FORM) return
        page = Page.TODAY; day = today; month = YearMonth.from(today)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = when (page) {
        Page.TODAY -> @Suppress("DEPRECATION") super.onBackPressed()
        Page.FORM -> go(backTo)
        else -> go(Page.TODAY)
    }

    private fun go(p: Page) {
        if (p != page && (p == Page.TODAY || p == Page.CALENDAR)) { day = today; month = YearMonth.from(today) }
        page = p
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(body.windowToken, 0)
        draw()
        scroll.scrollTo(0, 0)
    }

    private fun changed() { Store.save(this); Reminders.tidy(this); Reminders.schedule(this); draw() }

    fun draw() {
        val bars = page != Page.FORM && page != Page.SETTINGS
        nav.visibility = if (bars) View.VISIBLE else View.GONE
        fab.visibility = if ((page == Page.TODAY || page == Page.LIST) && book.items.any { it.to == null }) View.VISIBLE else View.GONE
        if (scroll.width > 0) widths(scroll.width)
        if (page == Page.FORM) return // built once, so typing is never lost
        body.removeAllViews()
        when (page) {
            Page.CALENDAR -> calendarPage()
            Page.NEXT -> nextPage()
            Page.LIST -> listPage()
            Page.SETTINGS -> settingsPage()
            else -> todayPage()
        }
        if (bars) drawNav()
    }

    private fun drawNav() {
        nav.removeAllViews()
        for (p in Page.values().filter { it.icon != 0 }) {
            val on = p == page
            nav.addView(Ui.asButton(Ui.row(this)).apply {
                gravity = Gravity.CENTER
                if (on) background = Ui.shape(context, R.color.nav_on, 27)
                addView(Ui.icon(context, p.icon, R.color.muted).apply { if (on) imageTintList = android.content.res.ColorStateList.valueOf(-1) })
                if (on) addView(Ui.text(context, p.label, 15f, weight = 600).apply { setTextColor(-1); maxLines = 1; setPadding(dp(8), 0, 0, 0) })
                contentDescription = p.label
                isSelected = on
                setOnClickListener { go(p) }
            }, Ui.lp(0, dp(54), if (on) 2.1f else 1f))
        }
    }

    private fun top(title: String, small: String = "", build: LinearLayout.() -> Unit = {}) {
        body.addView(Ui.row(this).apply {
            minimumHeight = dp(52)
            addView(Ui.col(context).apply {
                if (small.isNotEmpty()) addView(Ui.small(context, small))
                addView(Ui.title(context, title))
            }, Ui.lp(0, WRAP, 1f))
            build()
        })
    }

    private fun card(build: LinearLayout.() -> Unit) = body.addView(Ui.card(this).apply(build), Ui.lp(top = dp(14)))

    // ---- Today

    private fun todayPage() {
        val c = this
        val name = when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> Words.weekday(day.dayOfWeek.value, TextStyle.FULL) }
        top(name, "${Words.weekday(day.dayOfWeek.value, TextStyle.FULL)} ${day.dayOfMonth} ${Words.month(day)}") {
            addView(Ui.iconButton(c, R.drawable.i_left, "Day before") { day = day.minusDays(1); draw() })
            addView(Ui.iconButton(c, R.drawable.i_right, "Day after") { day = day.plusDays(1); draw() })
            addView(Ui.iconButton(c, R.drawable.i_gear, "Settings") { go(Page.SETTINGS) })
        }
        if (book.items.none { it.to == null }) {
            card {
                addView(Ui.title(c, "What should I remind you of?", 22f))
                addView(Ui.small(c, "Something for every day, the first of the month, a birthday, or two months before something expires. It stays on this phone."), Ui.lp(top = dp(8)))
                addView(Ui.button(c, "Add the first one", true) { form(null) }, Ui.lp(top = dp(16)))
            }
            return
        }
        val late = if (day == today) book.late(today) else emptyList()
        val all = late + book.due(day)
        val done = all.count { book.tickedAt(it) != null }
        if (day <= today && all.isNotEmpty()) body.addView(Ui.row(c).apply {
            background = Stripes(c)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            addView(Ui.col(c).apply {
                val left = all.size - done
                fun white(t: TextView, soft: Boolean = false) = t.apply { setTextColor(if (soft) 0xE0FFFFFF.toInt() else -1) }
                addView(white(Ui.small(c, if (day == today) "Left today" else "Not done"), true))
                addView(white(Ui.text(c, if (left == 0) "All done" else "$left", if (left == 0) 38f else 52f, weight = 800)).apply { includeFontPadding = false })
                addView(white(Ui.small(c, "$done of ${all.size} done"), true))
            }, Ui.lp(0, WRAP, 1f))
            addView(RingView(c, done.toFloat() / all.size), Ui.lp(dp(92), dp(92)))
        }, Ui.lp(top = dp(14)))
        if (late.isNotEmpty()) card { addView(Ui.head(c, "Still to do")); late.forEachIndexed { i, x -> addView(tickLine(x, i == 0)) } }
        dayCards()
        val next = coming(1).firstOrNull()
        if (day == today && next != null) body.addView(Ui.card(c).apply {
            addView(comingLine(next, true) { go(Page.NEXT) })
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }, Ui.lp(top = dp(14)))
    }

    /** The checklist of [day]: one card per time of day, then the things counted when needed. */
    private fun dayCards() {
        val c = this
        val due = book.due(day)
        val need = if (day <= today) book.asNeeded(day) else emptyList()
        for ((name, l) in due.groupBy { if (it.slot == EXACT) Words.time(it.item.at) else it.slot }) card {
            addView(Ui.head(c, name))
            l.forEachIndexed { i, x -> addView(tickLine(x, i == 0)) }
        }
        if (day <= today && due.count { book.tickedAt(it) == null } > 1) body.addView(Ui.button(c, "Tick everything") {
            due.forEach { book.tick(it, true, LocalDateTime.now()) }; changed()
        }, Ui.lp(top = dp(14)))
        if (need.isNotEmpty()) card {
            addView(Ui.head(c, "When needed"))
            need.forEachIndexed { i, m ->
                addView(Ui.line(c, i == 0).apply {
                    val l = book.counts(day, m.id)
                    val last = l.lastOrNull { it.isNotEmpty() }
                    addView(Ui.twoLines(c, m.name, if (l.isEmpty()) m.note.ifEmpty { "None logged" } else if (last == null) "Logged" else "Last at $last"), Ui.lp(0, WRAP, 1f))
                    addView(stepper("${l.size}", m.name, { book.removeCount(day, m.id); changed() }) { book.addCount(day, m.id, LocalDateTime.now()); changed() })
                })
            }
        }
        if (due.isEmpty() && need.isEmpty() && (day != today || book.late(today).isEmpty())) card {
            addView(Ui.head(c, if (day == today) "Nothing to do today" else "Nothing on this day"))
        }
    }

    private fun stepper(n: String, what: String, less: () -> Unit, more: () -> Unit) = Ui.row(this).apply {
        background = Ui.shape(context, R.color.soft, 18)
        addView(Ui.iconButton(context, R.drawable.i_minus, "One less, $what", less))
        addView(Ui.text(context, n, 22f, weight = 800).apply { gravity = Gravity.CENTER; minWidth = dp(34) })
        addView(Ui.iconButton(context, R.drawable.i_plus, "One more, $what", more))
    }

    private fun tickLine(x: Due, first: Boolean): View {
        val at = book.tickedAt(x)
        val lateSince = if (x.day != day && at == null) "Since ${Words.day(x.day, today)}" else ""
        val done = when {
            at == null -> ""
            at.isEmpty() -> "Done"
            at.length == 5 -> "Done $at"
            else -> "Done ${Words.day(LocalDate.parse(at.take(10)), today)}"
        }
        val sub = listOf(x.item.note, Words.about(x.item, x.event, if (day > today) day else today), lateSince, done).filter { it.isNotEmpty() }.joinToString(" · ")
        val future = x.day > today
        return Ui.line(this, first, if (future) null else ({ book.tick(x, at == null, LocalDateTime.now()); changed() })).apply {
            addView(Ui.twoLines(context, x.item.title, sub, if (lateSince.isEmpty()) R.color.muted else R.color.bad), Ui.lp(0, WRAP, 1f, end = dp(12)))
            if (!future) { addView(TickView(context, at != null), Ui.lp(dp(36), dp(36))); asCheckBox(at != null) }
        }
    }

    // ---- Calendar

    private fun calendarPage() {
        val c = this
        top("Calendar", "${Words.month(month.atDay(1))} ${month.year}") {
            addView(Ui.iconButton(c, R.drawable.i_left, "Previous month") { month = month.minusMonths(1); draw() })
            addView(Ui.iconButton(c, R.drawable.i_right, "Next month") { month = month.plusMonths(1); draw() })
        }
        card {
            setPadding(dp(10), dp(14), dp(10), dp(12))
            addView(Ui.row(c).apply {
                for (d in 1..7) addView(Ui.small(c, Words.weekday(d)).apply { textSize = 13f; gravity = Gravity.CENTER; maxLines = 1 }, Ui.lp(0, WRAP, 1f))
            })
            val pad = month.atDay(1).dayOfWeek.value - 1
            for (w in 0..(pad + month.lengthOfMonth() - 1) / 7) addView(Ui.row(c).apply {
                for (i in 0..6) {
                    val n = w * 7 + i - pad + 1
                    if (n !in 1..month.lengthOfMonth()) { addView(View(c), Ui.lp(0, dp(50), 1f)); continue }
                    val d = month.atDay(n)
                    val planned = d > today && book.due(d).any { it.item.dated }
                    val (a, b) = if (d > today) 0 to 0 else book.score(d)
                    val st = if (d > today) DayView.State.FUTURE else if (d == today) DayView.State.TODAY else DayView.State.NORMAL
                    addView(DayView(c, n, a, b, st, planned, d == day).apply {
                        contentDescription = "$n ${Words.month(d)}" + if (planned) ", something planned" else if (d > today) "" else if (b == 0) ", nothing due" else ", $a of $b done"
                        setOnClickListener { day = d; draw() }
                    }, Ui.lp(0, WRAP, 1f))
                }
            })
        }
        val (a, b) = if (day > today) 0 to 0 else book.score(day)
        body.addView(Ui.row(c).apply {
            setPadding(dp(2), dp(22), dp(2), 0)
            addView(Ui.title(c, if (day == today) "Today" else Words.day(day, today), 22f), Ui.lp(0, WRAP, 1f))
            if (b > 0) addView(Ui.small(c, "$a of $b done"))
        })
        dayCards()
    }

    // ---- Coming up

    /** The next turn of everything that goes by date, soonest first. */
    private fun coming(max: Int) = book.items.filter { it.to == null && it.dated }
        .mapNotNull { i -> i.next(today.plusDays(1))?.let { i to it } }.sortedBy { it.second.day }.take(max)

    private fun comingLine(x: Pair<Item, Turn>, first: Boolean, click: () -> Unit): View {
        val (i, t) = x
        return Ui.line(this, first, click).apply {
            addView(if (i.kind == Kind.BIRTHDAY) Ui.tile(context, R.drawable.i_cake, R.color.tile_c, R.color.tile_c_fg)
                else if (i.lead > 0) Ui.tile(context, R.drawable.i_bell, R.color.soft, R.color.accent)
                else Ui.tile(context, R.drawable.i_cal, R.color.tile_f, R.color.tile_f_fg))
            val about = if (i.kind == Kind.BIRTHDAY && t.day != t.event) "Birthday on ${Words.day(t.event, today)}"
                else if (i.lead > 0 && i.kind != Kind.BIRTHDAY) (i.what.ifEmpty { "Date" }) + ": " + Words.day(t.event, today) else ""
            addView(Ui.twoLines(context, i.title, listOf(i.note, about).filter { it.isNotEmpty() }.joinToString(" · ")), Ui.lp(0, WRAP, 1f, end = dp(10)))
            addView(Ui.col(context).apply {
                gravity = Gravity.END
                addView(Ui.text(context, "${t.day.dayOfMonth} ${Words.month(t.day, TextStyle.SHORT)}" + if (t.day.year == today.year || t.day < today.plusMonths(11)) "" else " ${t.day.year}", weight = 600), Ui.lp(WRAP))
                addView(Ui.small(context, Words.near(t.day, today)), Ui.lp(WRAP))
            }, Ui.lp(WRAP, WRAP))
        }
    }

    private fun nextPage() {
        val l = coming(100)
        top("Coming up")
        if (l.isEmpty()) card {
            addView(Ui.head(context, "Nothing planned yet"))
            addView(Ui.small(context, "Monthly, yearly and one-off reminders and birthdays show here."), Ui.lp(top = dp(4)))
            addView(Ui.button(context, "Add reminder", true) { form(null) }, Ui.lp(top = dp(14)))
        }
        for ((m, g) in l.groupBy { YearMonth.from(it.second.day) }) card {
            addView(Ui.head(context, Words.month(m.atDay(1)) + if (m.year == today.year) "" else " ${m.year}"))
            g.forEachIndexed { i, x -> addView(comingLine(x, i == 0) { form(x.first) }) }
        }
    }

    // ---- List

    private fun listPage() {
        val c = this
        top("List")
        val (old, now) = book.items.filter { it.to == null }.partition { book.finished(it, today) }
        fun lines(l: List<Item>, box: LinearLayout) = l.forEachIndexed { i, m ->
            box.addView(Ui.line(c, i == 0) { form(m) }.apply {
                addView(Ui.twoLines(c, m.title, Words.schedule(m, today)), Ui.lp(0, WRAP, 1f, end = dp(8)))
                addView(Ui.icon(c, R.drawable.i_right))
            })
        }
        if (now.isEmpty() && old.isEmpty()) card { addView(Ui.head(c, "Your list is empty")); addView(Ui.button(c, "Add the first one", true) { form(null) }, Ui.lp(top = dp(14))) }
        val (dated, daily) = now.partition { it.dated }
        if (daily.isNotEmpty()) card { addView(Ui.head(c, "Day to day")); lines(daily, this) }
        if (dated.isNotEmpty()) card { addView(Ui.head(c, "By date")); lines(dated, this) }
        if (old.isNotEmpty()) card { addView(Ui.head(c, "Finished")); lines(old, this) }
    }

    // ---- Settings

    private fun settingsPage() {
        val c = this
        val b = book
        top("Settings") { addView(Ui.iconButton(c, R.drawable.i_close, "Close") { go(Page.TODAY) }) }
        card {
            addView(Ui.row(c).apply {
                addView(Ui.head(c, "Reminders"), Ui.lp(0, WRAP, 1f))
                addView(Ui.chip(c, if (b.remind) "On" else "Off") { b.remind = !b.remind; changed(); if (b.remind) askNotify(true) }.apply {
                    Ui.paintChip(this, b.remind); minWidth = dp(72)
                    contentDescription = if (b.remind) "Reminders on" else "Reminders off"
                })
            })
            addView(Ui.small(c, "You only get one if something isn't ticked by then."), Ui.lp(top = dp(4)))
            if (b.remind) {
                for (s in SLOTS) addView(Ui.line(c, s == SLOTS[0]).apply {
                    addView(Ui.text(c, s), Ui.lp(0, WRAP, 1f))
                    val t = b.times.getValue(s)
                    addView(Ui.chip(c, Words.time(t)) { pickTime(t) { b.times[s] = it; changed() } }.apply {
                        Ui.paintChip(this, false); minWidth = dp(84)
                        contentDescription = "$s reminder at ${Words.time(t)}, change"
                    })
                })
                if (!Reminders.nm(c).areNotificationsEnabled()) addView(Ui.button(c, "Allow notifications", true) { askNotify(true) }, Ui.lp(top = dp(10)))
                if (!Reminders.onTime(c)) {
                    addView(Ui.small(c, "Reminders can come some minutes late until you allow alarms."), Ui.lp(top = dp(12)))
                    addView(Ui.button(c, "Allow on-time reminders", true) {
                        try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
                    }, Ui.lp(top = dp(8)))
                }
            }
        }
        card {
            addView(Ui.head(c, "App"))
            val status = Ui.small(c, "Build ${Updater.current(c)}. Your list and history stay on this phone.")
            addView(status, Ui.lp(top = dp(4)))
            lateinit var u: TextView
            u = Ui.button(c, "Check for update", true) { Updater.tap(c, status, u) }
            addView(u, Ui.lp(top = dp(14)))
            addView(Ui.button(c, "Privacy policy") {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://marv-mic.github.io/bedroom-light/privacy.html"))) } catch (_: Exception) {}
            }, Ui.lp(top = dp(10)))
        }
    }

    private fun pickTime(t: LocalTime, set: (LocalTime) -> Unit) =
        TimePickerDialog(this, { _, h, m -> set(LocalTime.of(h, m)) }, t.hour, t.minute, DateFormat.is24HourFormat(this)).show()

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

    private fun input(value: String, hintText: String) = EditText(this).apply {
        setText(value)
        hint = hintText
        textSize = 17f
        typeface = Ui.face(context, 400)
        setTextColor(getColor(R.color.fg))
        setHintTextColor(getColor(R.color.muted))
        background = Ui.shape(context, R.color.card, 16, R.color.line)
        setPadding(dp(14), dp(13), dp(14), dp(13))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        // Keep what is typed out of the keyboard's learned words.
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    /** Rows of choices. */
    private fun chips(names: List<String>, perRow: Int, isOn: (Int) -> Boolean, tap: (Int) -> Unit) = Ui.col(this).apply {
        val all = mutableListOf<TextView>()
        fun paint() = all.forEachIndexed { i, t -> Ui.paintChip(t, isOn(i)) }
        names.indices.chunked(perRow).forEachIndexed { n, r ->
            addView(Ui.row(context).apply {
                for (i in r) all += Ui.chip(context, names[i]) { tap(i); paint() }.also { addView(it, Ui.lp(0, WRAP, 1f, end = if (i == r.last() && r.size == perRow) 0 else dp(8))) }
                repeat(perRow - r.size) { addView(View(context), Ui.lp(0, 1, 1f, end = if (it == perRow - r.size - 1) 0 else dp(8))) }
            }, Ui.lp(top = if (n == 0) 0 else dp(8)))
        }
        paint()
    }

    private fun form(m: Item?) {
        backTo = if (page == Page.FORM) Page.LIST else page
        page = Page.FORM
        draw()
        scroll.scrollTo(0, 0)
        body.removeAllViews()
        val c = this
        // How often: every day, every other day, chosen days, monthly, yearly, once, birthday, when needed.
        val names = listOf("Every day", "Every other day", "Chosen days", "Every month", "Every year", "Just once", "Birthday", "When needed")
        var often = when {
            m == null -> 0
            m.slots.isEmpty() -> 7
            m.kind == Kind.MONTH -> 3
            m.kind == Kind.YEAR -> 4
            m.kind == Kind.ONCE -> 5
            m.kind == Kind.BIRTHDAY -> 6
            m.every > 1 -> 1
            m.days.size < 7 -> 2
            else -> 0
        }
        val slots = (m?.slots?.ifEmpty { null } ?: listOf(SLOTS[0])).toMutableSet()
        val days = m?.days.orEmpty().filter { m!!.days.size < 7 }.toMutableSet()
        var first = if (m == null || m.every == 1 || m.fallsOn(today)) 0 else 1
        var dom = m?.dom ?: today.dayOfMonth
        var date = m?.date
        var lead = m?.lead ?: 0
        var span = m?.span ?: Span.MONTHS
        var both = m?.both ?: false
        var at = m?.at ?: LocalTime.of(9, 0)

        val name = input(m?.name ?: "", "")
        val note = input(m?.note ?: "", "Note, if you want one")
        val what = input(m?.what ?: "", "For example: licence expires")
        val err = Ui.small(c, "", R.color.bad).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(dp(2), dp(12), 0, 0) }
        val more = Ui.col(c)

        fun build() = Item(m?.id ?: 0, name.text.toString().trim(), note.text.toString().trim(),
            if (often == 7) emptyList() else if (EXACT in slots) listOf(EXACT) else SLOTS.filter { it in slots },
            if (often == 2) days.sorted() else (1..7).toList(), today,
            every = if (often == 1) 2 else 1, start = today.plusDays(if (often == 1) first.toLong() else 0),
            kind = when (often) { 3 -> Kind.MONTH; 4 -> Kind.YEAR; 5 -> Kind.ONCE; 6 -> Kind.BIRTHDAY; else -> Kind.DAYS },
            dom = dom, date = if (often in 4..6) date else null, lead = if (often in 3..6) lead else 0, span = span, both = both && lead > 0,
            what = if (often in 3..5 && lead > 0) what.text.toString().trim() else "", at = at)

        fun problem(i: Item) = when {
            i.name.isEmpty() -> if (often == 6) "Whose birthday is it?" else "Say what to remind you of."
            often == 2 && days.isEmpty() -> "Choose at least one day."
            often in 4..6 && date == null -> "Choose the date."
            often != 7 && i.slots.isEmpty() -> "Choose a time."
            i.dated && i.next(today) == null -> "That date has already passed."
            else -> null
        }

        fun rebuild() {
            more.removeAllViews()
            err.text = ""
            name.hint = if (often == 6) "Whose birthday?" else "What to remind you of"
            fun label(s: String) = more.addView(Ui.label(c, s))
            if (often == 1) { label(if (m != null && m.every > 1) "Next one" else "First one"); more.addView(chips(listOf("Today", "Tomorrow"), 2, { it == first }) { first = it }) }
            if (often == 2) { label("Days"); more.addView(chips((1..7).map { Words.weekday(it) }, 7, { it + 1 in days }) { if (!days.remove(it + 1)) days.add(it + 1) }) }
            if (often == 3) {
                label("Day of the month")
                more.addView(chips((1..30).map { "$it" } + "Last", 7, { it + 1 == dom }) { dom = it + 1; rebuild() })
            }
            if (often in 4..6) {
                label(if (often == 6) "Date (with the birth year, it also tells you the age)" else "Date")
                more.addView(Ui.button(c, date?.let { "${it.dayOfMonth} ${Words.month(it)} ${it.year}" } ?: "Choose the date") {
                    val d = date ?: today
                    DatePickerDialog(c, { _, y, mo, dd -> date = LocalDate.of(y, mo + 1, dd); rebuild() }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                })
            }
            if (often in 3..6) {
                label("Remind me")
                more.addView(chips(listOf("On the day", "Earlier"), 2, { (it == 1) == (lead > 0) }) { lead = if (it == 0) 0 else maxOf(lead, 1); if (it == 1 && often == 3) span = Span.DAYS; rebuild() })
                if (lead > 0) {
                    more.addView(Ui.row(c).apply {
                        addView(stepper("$lead", "earlier", { if (lead > 1) { lead--; rebuild() } }) { if (lead < 99) { lead++; rebuild() } }, Ui.lp(WRAP, WRAP, end = dp(8)))
                        // A monthly reminder only makes sense some days or weeks ahead.
                        val spans = Span.values().take(if (often == 3) 2 else 3)
                        addView(chips(spans.map { it.name.lowercase() }, spans.size, { spans[it] == span }) { span = spans[it]; rebuild() }, Ui.lp(0, WRAP, 1f))
                    }, Ui.lp(top = dp(8)))
                    more.addView(chips(listOf("Also on the day"), 2, { both }) { both = !both; rebuild() }, Ui.lp(top = dp(8)))
                    if (often != 6) { label("What happens on that date?"); (what.parent as? LinearLayout)?.removeView(what); more.addView(what) }
                }
            }
            if (often != 7) {
                label("Time")
                val times = SLOTS + EXACT
                more.addView(chips(times.map { if (it == EXACT && EXACT in slots) "At ${Words.time(at)}" else it }, 3, { times[it] in slots }) {
                    val s = times[it]
                    err.text = ""
                    // "Any time" and "Exact time" stand alone; the times of day can be combined.
                    if (s == EXACT) { slots.clear(); slots.add(s); rebuild(); pickTime(at) { t -> at = t; rebuild() } }
                    else {
                        val was = EXACT in slots
                        if (s == ANY) { slots.clear(); slots.add(s) } else { slots.remove(ANY); slots.remove(EXACT); if (!slots.remove(s)) slots.add(s) }
                        if (was) rebuild()
                    }
                })
            }
            val i = build()
            val n = if (i.dated && (often == 3 || date != null)) i.next(today) else null
            if (n != null) more.addView(Ui.small(c, "Next reminder: ${Words.day(n.day, today)}, ${Words.near(n.day, today)}" +
                if (n.day != n.event) ". The date itself: ${Words.day(n.event, today)}" else "", R.color.fg).apply {
                background = Ui.shape(c, R.color.soft, 16); setPadding(dp(14), dp(12), dp(14), dp(12))
            }, Ui.lp(top = dp(16)))
        }

        top(if (m == null) "Add reminder" else "Edit") { addView(Ui.iconButton(c, R.drawable.i_close, "Close") { go(backTo) }) }
        body.addView(name, Ui.lp(top = dp(14)))
        body.addView(note, Ui.lp(top = dp(10)))
        card {
            addView(Ui.head(c, "How often"))
            addView(chips(names, 2, { it == often }) {
                // A birthday starts with a month's notice, and a word on the day.
                if (it == 6 && often != 6 && lead == 0) { lead = 1; span = Span.MONTHS; both = true }
                if (it == 3 && span == Span.MONTHS) { span = Span.DAYS; lead = 0 }
                often = it; rebuild()
            }, Ui.lp(top = dp(10)))
            addView(more)
        }
        rebuild()
        body.addView(err)
        body.addView(Ui.button(c, "Save", true) {
            val i = build()
            val p = problem(i)
            if (p != null) { err.text = p; return@button }
            book.save(i, today)
            saved()
        }, Ui.lp(top = dp(12)))
        if (m != null) body.addView(Ui.button(c, "Remove") {
            AlertDialog.Builder(c).setTitle("Remove ${m.title}?")
                .setMessage("It stops from today. Earlier days keep their history.")
                .setPositiveButton("Remove") { _, _ -> book.remove(m.id, today); saved() }
                .setNegativeButton("Keep", null).show()
        }, Ui.lp(top = dp(10)))
        if (m == null) {
            name.requestFocus()
            name.post { getSystemService(InputMethodManager::class.java).showSoftInput(name, 0) }
        }
    }

    private fun saved() {
        Store.save(this)
        Reminders.schedule(this)
        Reminders.tidy(this)
        go(backTo)
        if (book.remind && book.items.any { it.to == null && it.slots.isNotEmpty() }) askNotify(false)
    }
}
