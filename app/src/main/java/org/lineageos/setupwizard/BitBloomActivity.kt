/*
 * SPDX-FileCopyrightText: bitDroid
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard

import android.accounts.AccountManager
import android.animation.ValueAnimator
import android.app.UiModeManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject
import org.lineageos.setupwizard.base.BaseSetupWizardActivity
import org.lineageos.setupwizard.util.BloomBackground
import org.lineageos.setupwizard.util.BloomShapes
import org.lineageos.setupwizard.util.CookieDrawable

/**
 * bitDroid Bloom setup pages, drawn by hand (no setup-library layout) so they always look the
 * same: Hello, Make it yours, Your home, The good stuff, Google account and Done. The page comes
 * from the intent action.
 */
class BitBloomActivity : BaseSetupWizardActivity() {

    override val installFooterBar = false

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private fun c(id: Int, fb: Long) = BloomShapes.color(this, id, fb.toInt())
    // always Bloom lilac on these pages (at first boot Android's own colors are still teal)
    private val accent = 0xFFD0BCFF.toInt()
    private val onAccent = 0xFF21005D.toInt()
    private val tonal = 0xFF2E2840.toInt()
    private val muted = 0xFFCAC4D0.toInt()
    private val deepLilac = 0xFF4F378B.toInt()
    private val midLilac = 0xFF7F67BE.toInt()
    private val spinners = mutableListOf<ValueAnimator>()

    private val page: String
        get() = intent?.action?.substringAfterLast('.') ?: "BIT_HELLO"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val root = FrameLayout(this).apply {
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2A1B52.toInt(), 0xFF141020.toInt(), 0xFF0E0B16.toInt())),
                GradientDrawable().apply {
                    gradientType = GradientDrawable.RADIAL_GRADIENT
                    gradientRadius = 900f
                    setGradientCenter(0.2f, 0.05f)
                    colors = intArrayOf(0x887F67BE.toInt(), 0x007F67BE)
                },
                GradientDrawable().apply {
                    gradientType = GradientDrawable.RADIAL_GRADIENT
                    gradientRadius = 800f
                    setGradientCenter(0.95f, 0.95f)
                    colors = intArrayOf(0x66B0447A.toInt(), 0x00B0447A)
                },
            ))
        }
        setContentView(root)
        // system back gesture does the same as our back arrow
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page == "BIT_HELLO") return
                goBack()
            }
        })
        // no Google apps on this build: no Google sign-in page
        if (page == "BIT_GOOGLE" && runCatching { packageManager.getPackageInfo("com.google.android.gms", 0) }.isFailure) {
            nextAction(RESULT_OK)
            return
        }
        when (page) {
            "BIT_HELLO" -> hello(root)
            "BIT_YOURS" -> yours(root)
            "BIT_HOME" -> home(root)
            "BIT_FEATURES" -> features(root)
            "BIT_GOOGLE" -> google(root)
            "BIT_LANG" -> lang(root)
            "BIT_WIFI" -> wifi(root)
            "BIT_TIME" -> time(root)
            "BIT_PRIVACY" -> privacy(root)
            "BIT_LOCK" -> lock(root)
            else -> done(root)
        }
    }

    private val previousOf = mapOf(
        "locale" to "welcome", "network_setup" to "locale", "bit_google" to "network_setup",
        "datetime" to "bit_google", "location_settings" to "datetime",
        "lockscreen_settings" to "location_settings", "theme_settings" to "lockscreen_settings",
        "bit_home" to "theme_settings", "bit_features" to "bit_home", "bit_done" to "bit_features",
    )
    private val pageOf = mapOf(
        "welcome" to "BIT_HELLO", "locale" to "BIT_LANG", "network_setup" to "BIT_WIFI",
        "bit_google" to "BIT_GOOGLE", "datetime" to "BIT_TIME", "location_settings" to "BIT_PRIVACY",
        "lockscreen_settings" to "BIT_LOCK", "theme_settings" to "BIT_YOURS", "bit_home" to "BIT_HOME",
        "bit_features" to "BIT_FEATURES", "bit_done" to "BIT_DONE",
    )

    private fun goBack() {
        // bitDroid: every page opens the next one on top of itself, so the page before is still
        // right underneath. Closing this one shows it again, exactly as you left it.
        if (!isTaskRoot) {
            setResult(RESULT_CANCELED, Intent().putExtra("onBackPressed", true))
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            return
        }
        val bundle = intent?.getBundleExtra(EXTRA_WIZARD_BUNDLE)
        val here = bundle?.getString(EXTRA_ACTION_ID)
        var prev = here?.let { previousOf[it] }
        // no Google apps: the Google page skips itself, so going back skips it too
        if (prev == "bit_google" && runCatching { packageManager.getPackageInfo("com.google.android.gms", 0) }.isFailure) {
            prev = previousOf[prev]
        }
        val target = prev?.let { pageOf[it] }
        if (bundle == null || prev == null || target == null) {
            finish(); return
        }
        val back = Intent(intent).setAction("org.lineageos.setupwizard.$target")
            .putExtra(EXTRA_WIZARD_BUNDLE, Bundle(bundle).apply { putString(EXTRA_ACTION_ID, prev) })
        back.flags = 0
        runCatching { startActivity(back) }
        finish()
    }

    override fun onDestroy() {
        bioSession?.cancel()
        bioSession = null
        spinners.forEach { it.cancel() }
        ticker.removeCallbacksAndMessages(null)
        receivers.forEach { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }

    // ------------------------------------------------------------------ building blocks

    private fun text(s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    /** A cookie that slowly turns, with optional content on top. */
    private fun cookie(sizeDp: Int, color: Int, lobes: Int = 9, spin: Boolean = true, content: View? = null): FrameLayout {
        val f = FrameLayout(this)
        val shape = View(this).apply { background = CookieDrawable(color, lobes) }
        f.addView(shape, FrameLayout.LayoutParams(dp(sizeDp.toFloat()), dp(sizeDp.toFloat())))
        if (spin) {
            ValueAnimator.ofFloat(0f, 360f).apply {
                duration = (16000L + sizeDp * 40L)
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { shape.rotation = it.animatedValue as Float }
                start()
                spinners += this
            }
        }
        content?.let { f.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)) }
        return f
    }

    /** A pill button that squishes when pressed. */
    private fun pill(label: String, filled: Boolean, onClick: () -> Unit) = text(label, 16f, if (filled) onAccent else muted, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(58f)
        background = GradientDrawable().apply {
            cornerRadius = dp(29f).toFloat()
            setColor(if (filled) accent else Color.TRANSPARENT)
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3f)).setDuration(260).start()
            }
            false
        }
        setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CONFIRM); onClick() }
    }

    /** Round back arrow (goes to the previous setup page). */
    private fun backButton(onBack: (() -> Unit)? = null) = text("←", 22f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tonal) }
        contentDescription = "Back"
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3f)).setDuration(220).start()
            }
            false
        }
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (onBack != null) onBack() else goBack()
        }
    }

    private fun dots(index: Int, count: Int = 9) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        for (k in 0 until count) addView(View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4f).toFloat()
                setColor(if (k == index) accent else 0x40FFFFFF)
            }
        }, LinearLayout.LayoutParams(dp(if (k == index) 22f else 7f), dp(7f)).apply { marginStart = dp(3f); marginEnd = dp(3f) })
    }

    /** Header, scrolling content and a footer with dots, Skip and Next. */
    private fun page(root: FrameLayout, index: Int, title: String, sub: String, next: String = "Next",
                     skip: Boolean = true, build: LinearLayout.() -> Unit) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24f), dp(18f), dp(24f), 0) }
        // (the back button lives in the footer now, next to Skip and Next)
        col.addView(View(this), LinearLayout.LayoutParams(1, dp(28f)))
        col.addView(text(title, 31f, Color.WHITE, true))
        col.addView(text(sub, 15f, muted).apply { setPadding(0, dp(8f), 0, dp(16f)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.build()
        col.addView(ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(dots(index), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20f)).apply { topMargin = dp(10f) })
        val row = LinearLayout(this).apply { setPadding(0, dp(12f), 0, dp(30f)); gravity = Gravity.CENTER_VERTICAL }
        if (page != "BIT_HELLO") row.addView(backButton(), LinearLayout.LayoutParams(dp(52f), dp(52f)).apply { marginEnd = dp(10f) })
        if (skip) row.addView(pill("Skip", false) { onSkipPressed() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        else row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(pill(next, true) { onNextPressed() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f))
        col.addView(row)
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** A tonal card with a cookie icon, a title and a line under it. */
    private fun card(icon: String, title: String, sub: String, selected: Boolean = false, end: View? = null, onClick: (() -> Unit)? = null) =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = GradientDrawable().apply { cornerRadius = dp(26f).toFloat(); setColor(if (selected) accent else tonal) }
            addView(cookie(44, if (selected) onAccent else accent, spin = false,
                content = text(icon, 18f, if (selected) accent else onAccent, true)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f), 0, 0, 0)
                addView(text(title, 15.5f, if (selected) onAccent else Color.WHITE, true))
                addView(text(sub, 12.5f, if (selected) onAccent else muted))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            end?.let { addView(it) }
            onClick?.let { cb -> setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); cb() } }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
        }

    // ------------------------------------------------------------------ pages

    private fun hello(root: FrameLayout) {
        val stack = FrameLayout(this)
        stack.addView(cookie(270, deepLilac), FrameLayout.LayoutParams(dp(270f), dp(270f), Gravity.CENTER))
        stack.addView(cookie(180, midLilac, lobes = 4), FrameLayout.LayoutParams(dp(180f), dp(180f), Gravity.CENTER))
        stack.addView(cookie(100, accent, lobes = 12, content = text("hi", 34f, onAccent, true)), FrameLayout.LayoutParams(dp(100f), dp(100f), Gravity.CENTER))
        root.addView(stack, FrameLayout.LayoutParams(dp(280f), dp(280f), Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(120f) })
        listOf("hola" to Pair(36f, 420f), "bonjour" to Pair(270f, 110f), "こんにちは" to Pair(46f, 96f), "ciao" to Pair(300f, 380f)).forEach { (w, p) ->
            val t = text(w, 13f, muted)
            t.alpha = 0f
            root.addView(t, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(p.first); topMargin = dp(p.second)
            })
            t.animate().alpha(0.7f).translationY(-dp(10f).toFloat()).setStartDelay((200..900).random().toLong()).setDuration(1400).start()
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(text("bitDroid", 44f, Color.WHITE, true).apply {
            // escape hatch: hold "bitDroid" for 5 seconds to finish setup right away
            var hold: Runnable? = null
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        hold = Runnable {
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            runCatching {
                                Settings.Global.putInt(contentResolver, Settings.Global.DEVICE_PROVISIONED, 1)
                                Settings.Secure.putInt(contentResolver, Settings.Secure.USER_SETUP_COMPLETE, 1)
                            }
                            runCatching { org.lineageos.setupwizard.util.SetupWizardUtils.finishSetupWizard(this@BitBloomActivity) }
                                .onFailure { finishAffinity() }
                        }
                        v.postDelayed(hold, 5000)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> hold?.let { v.removeCallbacks(it) }
                }
                true
            }
        })
        col.addView(text("Made by Alex Desrosier", 15f, muted).apply { setPadding(0, dp(4f), 0, 0) })
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(430f) })
        root.addView(pill("Let's go", true) { nextAction(RESULT_OK) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(24f); rightMargin = dp(24f); bottomMargin = dp(34f)
        })
    }

    private fun yours(root: FrameLayout) = page(root, 6, "Make it yours", "Pick a color and a mode. Everything follows them.") {
        val ui = getSystemService(UiModeManager::class.java)
        // colors: from the wallpaper, or one of five Bloom colors
        val colors = listOf("From wallpaper" to 0, "Lilac" to 0xFFB69DF8.toInt(), "Rose" to 0xFFF48FB1.toInt(),
            "Mint" to 0xFF7FD8BE.toInt(), "Amber" to 0xFFFFB26B.toInt(), "Sky" to 0xFF8AB4F8.toInt())
        var chosen = 0
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun redraw() {
            row.removeAllViews()
            colors.forEachIndexed { i, (name, col) ->
                val swatch = cookie(52, if (col == 0) accent else col, lobes = listOf(9, 4, 12, 9, 4, 12)[i], spin = i == chosen,
                    content = if (i == chosen) text("✓", 20f, onAccent, true) else null)
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    addView(swatch)
                    addView(text(if (i == 0) "Wallpaper" else name, 11f, muted).apply { gravity = Gravity.CENTER })
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        chosen = i
                        runCatching {
                            val js = JSONObject()
                            if (col != 0) {
                                js.put("android.theme.customization.color_source", "preset")
                                js.put("android.theme.customization.system_palette", String.format("%06X", col and 0xFFFFFF))
                                js.put("android.theme.customization.accent_color", String.format("%06X", col and 0xFFFFFF))
                            } else js.put("android.theme.customization.color_source", "home_wallpaper")
                            Settings.Secure.putString(contentResolver, "theme_customization_overlay_packages", js.toString())
                        }
                        redraw()
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        redraw()
        addView(row)
        val modes = LinearLayout(context).apply { setPadding(0, dp(22f), 0, 0) }
        listOf("Dark" to UiModeManager.MODE_NIGHT_YES, "Light" to UiModeManager.MODE_NIGHT_NO, "Auto" to UiModeManager.MODE_NIGHT_AUTO).forEach { (label, mode) ->
            val on = ui?.nightMode == mode || (mode == UiModeManager.MODE_NIGHT_YES && ui?.nightMode == UiModeManager.MODE_NIGHT_CUSTOM)
            modes.addView(pill(label, on) {
                runCatching { if (mode == UiModeManager.MODE_NIGHT_AUTO) ui?.setNightMode(mode) else ui?.setNightModeActivated(mode == UiModeManager.MODE_NIGHT_YES) }
                recreate()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6f) })
        }
        addView(modes)
        addView(text("Living Bloom is your wallpaper. Change it any time from the home screen.", 13f, muted).apply { setPadding(0, dp(18f), 0, 0) })
    }

    private fun home(root: FrameLayout) = page(root, 7, "Your home", "Bloom 2 is ready. A few things to try:") {
        addView(card("↑", "Swipe up", "Open the app library"))
        addView(card("✋", "Hold an app", "Peek inside without opening it"))
        addView(card("↓", "Swipe down on an app", "See its notifications"))
        addView(card("●", "Tap the island", "Music, downloads and timers open right there"))
        addView(card("⚡", "Plug in", "A ring fills up around the camera"))
    }

    private fun features(root: FrameLayout) = page(root, 8, "The good stuff", "All on. Change any of it later in bitDroid enhancements.") {
        fun toggle(icon: String, title: String, sub: String, table: String, key: String, def: Int) {
            val sw = Switch(context).apply {
                isChecked = runCatching {
                    if (table == "secure") Settings.Secure.getInt(contentResolver, key, def) == 1
                    else Settings.System.getInt(contentResolver, key, def) == 1
                }.getOrDefault(def == 1)
                thumbTintList = ColorStateList.valueOf(onAccent)
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, 0x55FFFFFF))
                setOnCheckedChangeListener { _, on ->
                    runCatching {
                        if (table == "secure") Settings.Secure.putInt(contentResolver, key, if (on) 1 else 0)
                        else Settings.System.putInt(contentResolver, key, if (on) 1 else 0)
                    }
                }
            }
            addView(card(icon, title, sub, end = sw) { sw.toggle() })
        }
        toggle("◉", "Dynamic island", "Music, timers and directions around the camera", "secure", "bitdroid_island", 1)
        toggle("✦", "Edge Bloom", "Edges glow for new notifications", "system", "bitdroid_edge_bloom", 1)
        toggle("≋", "Bloom haptics", "Soft, springy vibrations", "system", "bitdroid_bloom_haptics", 1)
        toggle("▣", "Album art takeover", "The lock screen becomes the album cover", "secure", "bitdroid_art_takeover", 0)
    }

    private fun google(root: FrameLayout) = page(root, 2, "Google account", "Sign in for the Play Store, or do it later in Settings.", next = "Sign in") {
        addView(card("G", "Play Store and Google apps", "Sign in now to start downloading apps"))
        addView(card("☁", "Your stuff stays on the phone", "Contacts and photos only sync if you want them to"))
        // "Sign in" opens Google's own sign-in, then comes back to the next page
    }

    // ------------------------------------------------------------------ more pages

    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val receivers = mutableListOf<android.content.BroadcastReceiver>()

    private fun listen(vararg actions: String, onEvent: () -> Unit) {
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) = onEvent()
        }
        val f = android.content.IntentFilter().apply { actions.forEach { addAction(it) } }
        runCatching { registerReceiver(r, f, android.content.Context.RECEIVER_EXPORTED) }.onSuccess { receivers += r }
    }

    /** A rounded search / text field in the Bloom tonal color. */
    private fun field(hint: String, password: Boolean = false) = android.widget.EditText(this).apply {
        this.hint = hint
        setHintTextColor(0x99CAC4D0.toInt())
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isSingleLine = true
        setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
        background = GradientDrawable().apply { cornerRadius = dp(26f).toFloat(); setColor(tonal); setStroke(dp(1.5f), 0x557F67BE) }
        if (password) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    /** A sheet that slides up over the page (Wi-Fi password, time zones). */
    private fun sheet(root: FrameLayout, title: String, center: Boolean = false, build: LinearLayout.(close: () -> Unit) -> Unit) {
        val scrim = FrameLayout(this).apply { setBackgroundColor(0xAA000000.toInt()); isClickable = true }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(22f), dp(22f), dp(26f))
            background = GradientDrawable().apply {
                val r = dp(32f).toFloat()
                cornerRadii = if (center) floatArrayOf(r, r, r, r, r, r, r, r) else floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(0xFF1D1A26.toInt())
            }
            addView(text(title, 22f, Color.WHITE, true).apply { setPadding(0, 0, 0, dp(14f)) })
        }
        val close = {
            card.animate().translationY(card.height.toFloat()).setDuration(200).start()
            scrim.animate().alpha(0f).setDuration(200).withEndAction { root.removeView(scrim) }.start()
            Unit
        }
        scrim.setOnClickListener { close() }
        card.isClickable = true
        card.build(close)
        scrim.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            if (center) Gravity.CENTER else Gravity.BOTTOM).apply { if (center) { leftMargin = dp(16f); rightMargin = dp(16f) } })
        if (center) {
            // keep the card above the keyboard: slide it up by however much the keyboard covers
            scrim.setOnApplyWindowInsetsListener { _, ins ->
                val ime = ins.getInsets(android.view.WindowInsets.Type.ime()).bottom
                val loc = IntArray(2); card.getLocationOnScreen(loc)
                val cardBottom = loc[1] - card.translationY + card.height
                val screenH = resources.displayMetrics.heightPixels
                val overlap = cardBottom - (screenH - ime) + dp(16f)
                card.animate().translationY(if (ime > 0 && overlap > 0) -overlap else 0f).setDuration(180).start()
                ins
            }
        }
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(180).start()
        if (center) {
            card.scaleX = 0.85f; card.scaleY = 0.85f
            card.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(1.5f)).setDuration(280).start()
        } else {
            card.translationY = dp(400f).toFloat()
            card.animate().translationY(0f).setInterpolator(OvershootInterpolator(0.8f)).setDuration(320).start()
        }
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()

    // Language ---------------------------------------------------------------

    private fun lang(root: FrameLayout) = page(root, 0, "Language", "Pick the language your phone speaks.") {
        val current = java.util.Locale.getDefault()
        val tags = runCatching { com.android.internal.app.LocalePicker.getSupportedLocales(context).toList() }
            .getOrDefault(emptyList()) +
            listOf("en-US", "es-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-BR", "ja-JP", "ko-KR", "zh-CN", "ru-RU", "ar-EG", "hi-IN")
        // every locale the phone has, minus the test ones, grouped by language
        val all = tags.map { java.util.Locale.forLanguageTag(it.replace('_', '-')) }
            .filter { it.language.length in 2..3 && it.country !in setOf("XA", "XB", "XC") }
            .distinctBy { it.toLanguageTag() }
        val byLang = all.groupBy { it.language }
        // the one variant to use for each language: yours if it's that language, then your
        // country's (es-US for Spanish in the US), then the usual home of the language
        val home = mapOf("en" to "US", "es" to "US", "pt" to "BR", "fr" to "FR", "de" to "DE", "zh" to "CN", "ar" to "EG")
        fun pick(lang: String): java.util.Locale {
            val v = byLang[lang].orEmpty()
            return v.firstOrNull { it.language == current.language && it.country == current.country }
                ?: v.firstOrNull { it.country == current.country }
                ?: v.firstOrNull { it.country == home[lang] }
                ?: v.firstOrNull { it.country.isEmpty() }
                ?: v.first()
        }
        fun native(l: java.util.Locale) = java.util.Locale(l.language).let { it.getDisplayLanguage(it) }.replaceFirstChar { it.titlecase(l) }
        val pinned = listOf("en", "es")
        val langs = byLang.keys.sortedWith(compareBy<String> { if (it in pinned) pinned.indexOf(it) else 99 }
            .thenBy { native(java.util.Locale(it)).lowercase() })
        val search = field("Search languages")
        addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(list)
        fun show(q: String) {
            list.removeAllViews()
            langs.filter { l ->
                q.isEmpty() || native(java.util.Locale(l)).contains(q, true) ||
                    java.util.Locale(l).getDisplayLanguage(java.util.Locale.ENGLISH).contains(q, true)
            }.forEach { l ->
                val loc = pick(l)
                val on = l == current.language
                list.addView(card(l.uppercase().take(2), native(loc),
                    java.util.Locale(l).getDisplayLanguage(java.util.Locale.ENGLISH), selected = on) {
                    runCatching { (application as SetupWizardApp).ignoreSimLocale = true }
                    runCatching { com.android.internal.app.LocalePicker.updateLocale(loc) }
                })
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) = show(e?.toString()?.trim() ?: "")
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        })
        show("")
    }

    // Wi-Fi ------------------------------------------------------------------

    private fun bars(level: Int) = "▂▄▆█".take((level + 1).coerceIn(1, 4))

    private fun wifi(root: FrameLayout) = page(root, 1, "Wi-Fi", "Connect to get your apps and Google account. You can use mobile data instead.") {
        val wm = getSystemService(android.net.wifi.WifiManager::class.java)
        if (wm == null) { addView(card("!", "No Wi-Fi here", "You can keep going")); return@page }
        runCatching { if (!wm.isWifiEnabled) @Suppress("DEPRECATION") wm.setWifiEnabled(true) }
        val status = text("Looking for networks…", 13f, muted).apply { setPadding(dp(4f), 0, 0, dp(4f)) }
        var lastConnected: String? = null
        addView(status)
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(list)
        addView(pill("More options", false) {
            runCatching { startActivity(Intent("android.net.wifi.PICK_WIFI_NETWORK").putExtra("extra_prefs_show_button_bar", true)) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        fun refresh() {
            val connected = runCatching { wm.connectionInfo?.ssid?.trim('"') }.getOrNull()
                ?.takeIf { it.isNotEmpty() && it != "<unknown ssid>" }
            val results = runCatching { wm.scanResults }.getOrDefault(emptyList())
                .filter { !it.SSID.isNullOrEmpty() }
                .groupBy { it.SSID }.map { (_, v) -> v.maxBy { it.level } }
                .sortedWith(compareByDescending<android.net.wifi.ScanResult> { it.SSID == connected }.thenByDescending { it.level })
            if (connected != null && wifiJoining && wifiCountdown == null) startWifiCountdown(status, connected)
            if (connected != lastConnected && connected == null) cancelWifiCountdown()
            lastConnected = connected
            status.text = if (wifiCountdown != null) status.text
                else if (connected != null) "Connected to $connected" else if (results.isEmpty()) "Looking for networks…" else "Choose a network"
            list.removeAllViews()
            results.take(30).forEach { sr ->
                val caps = sr.capabilities ?: ""
                val secured = caps.contains("PSK") || caps.contains("SAE") || caps.contains("EAP") || caps.contains("WEP")
                val level = android.net.wifi.WifiManager.calculateSignalLevel(sr.level, 4)
                val on = sr.SSID == connected
                list.addView(card(bars(level), sr.SSID, if (on) "Connected" else if (secured) "Secured" else "Open", selected = on) {
                    if (on) return@card
                    when {
                        caps.contains("EAP") || caps.contains("WEP") ->
                            runCatching { startActivity(Intent("android.net.wifi.PICK_WIFI_NETWORK")) }
                        secured -> sheet(root, sr.SSID, center = true) { close ->
                            val pw = field("Password", password = true)
                            addView(pw)
                            val showRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6f), dp(8f), 0, dp(8f)) }
                            val sw = Switch(context).apply {
                                thumbTintList = ColorStateList.valueOf(onAccent)
                                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, 0x55FFFFFF))
                                setOnCheckedChangeListener { _, v ->
                                    pw.inputType = android.text.InputType.TYPE_CLASS_TEXT or
                                        (if (v) android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
                                    pw.setSelection(pw.text.length)
                                }
                            }
                            showRow.addView(sw)
                            showRow.addView(text("Show password", 14f, muted).apply { setPadding(dp(8f), 0, 0, 0) })
                            addView(showRow)
                            addView(pill("Connect", true) {
                                cancelWifiCountdown(); wifiJoining = true
                                connect(wm, sr, pw.text.toString()) { refresh() }
                                close()
                            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
                            pw.requestFocus()
                            pw.postDelayed({
                                getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(pw, 0)
                            }, 250)
                        }
                        else -> { cancelWifiCountdown(); wifiJoining = true; connect(wm, sr, null) { refresh() } }
                    }
                })
            }
        }
        listen(android.net.wifi.WifiManager.SCAN_RESULTS_AVAILABLE_ACTION,
            android.net.wifi.WifiManager.NETWORK_STATE_CHANGED_ACTION,
            android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION) { refresh() }
        val scan = object : Runnable {
            override fun run() { runCatching { @Suppress("DEPRECATION") wm.startScan() }; ticker.postDelayed(this, 10_000) }
        }
        ticker.post(scan)
        refresh()
    }

    private fun connect(wm: android.net.wifi.WifiManager, sr: android.net.wifi.ScanResult, password: String?, done: () -> Unit) {
        val caps = sr.capabilities ?: ""
        @Suppress("DEPRECATION")
        val conf = android.net.wifi.WifiConfiguration().apply {
            SSID = "\"" + sr.SSID + "\""
            when {
                password == null -> setSecurityParams(android.net.wifi.WifiConfiguration.SECURITY_TYPE_OPEN)
                caps.contains("SAE") && !caps.contains("PSK") -> {
                    setSecurityParams(android.net.wifi.WifiConfiguration.SECURITY_TYPE_SAE)
                    preSharedKey = "\"" + password + "\""
                }
                else -> {
                    setSecurityParams(android.net.wifi.WifiConfiguration.SECURITY_TYPE_PSK)
                    preSharedKey = "\"" + password + "\""
                }
            }
        }
        toast("Connecting to ${sr.SSID}…")
        runCatching {
            wm.connect(conf, object : android.net.wifi.WifiManager.ActionListener {
                override fun onSuccess() { runOnUiThread { done() } }
                override fun onFailure(reason: Int) { runOnUiThread { toast("Couldn't connect to ${sr.SSID}"); done() } }
            })
        }.onFailure { toast("Couldn't connect. Try More options.") }
    }

    // Date & time ------------------------------------------------------------

    private fun time(root: FrameLayout) = page(root, 3, "Date & time", "Usually right already. Check your time zone.") {
        val clock = text("", 64f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        val date = text("", 16f, muted).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(14f)) }
        val face = cookie(250, deepLilac, lobes = 12)
        val stack = FrameLayout(context)
        stack.addView(face, FrameLayout.LayoutParams(dp(250f), dp(250f), Gravity.CENTER))
        stack.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(clock); addView(date)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(stack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260f)))
        val zoneCard = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(zoneCard)
        fun is24() = android.text.format.DateFormat.is24HourFormat(this@BitBloomActivity)
        fun tick() {
            val now = java.util.Date()
            clock.text = java.text.SimpleDateFormat(if (is24()) "HH:mm" else "h:mm", java.util.Locale.getDefault()).format(now)
            date.text = java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(now)
        }
        fun zoneLabel(id: String): String {
            val tz = java.util.TimeZone.getTimeZone(id)
            val off = tz.getOffset(System.currentTimeMillis()) / 60000
            val gmt = String.format("GMT%s%02d:%02d", if (off < 0) "-" else "+", Math.abs(off) / 60, Math.abs(off) % 60)
            return "${id.substringAfterLast('/').replace('_', ' ')} · $gmt"
        }
        fun redraw() {
            zoneCard.removeAllViews()
            zoneCard.addView(card("◷", "Time zone", zoneLabel(java.util.TimeZone.getDefault().id)) {
                sheet(root, "Time zone") { close ->
                    val search = field("Search cities")
                    addView(search)
                    val zl = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    addView(ScrollView(context).apply { addView(zl); isVerticalScrollBarEnabled = false },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(380f)))
                    val ids = java.util.TimeZone.getAvailableIDs().filter {
                        it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV") && !it.startsWith("US/") && it.first().isUpperCase()
                    }.sortedBy { java.util.TimeZone.getTimeZone(it).getOffset(System.currentTimeMillis()) }
                    fun fill(q: String) {
                        zl.removeAllViews()
                        ids.filter { q.isEmpty() || it.replace('_', ' ').contains(q, true) }.take(80).forEach { id ->
                            zl.addView(card("◷", id.substringAfterLast('/').replace('_', ' '), zoneLabel(id).substringAfter("· ") + " · " + id.substringBefore('/')) {
                                runCatching { getSystemService(android.app.AlarmManager::class.java).setTimeZone(id) }
                                close(); redraw(); tick()
                            })
                        }
                    }
                    search.addTextChangedListener(object : android.text.TextWatcher {
                        override fun afterTextChanged(e: android.text.Editable?) = fill(e?.toString()?.trim() ?: "")
                        override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                        override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                    })
                    fill("")
                }
            })
        }
        redraw()
        fun toggle(icon: String, title: String, sub: String, get: () -> Boolean, set: (Boolean) -> Unit) {
            val sw = Switch(context).apply {
                isChecked = runCatching { get() }.getOrDefault(true)
                thumbTintList = ColorStateList.valueOf(onAccent)
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, 0x55FFFFFF))
                setOnCheckedChangeListener { _, on -> runCatching { set(on) }; redraw(); tick() }
            }
            addView(card(icon, title, sub, end = sw) { sw.toggle() })
        }
        toggle("⟳", "Set time automatically", "From your network", {
            Settings.Global.getInt(contentResolver, Settings.Global.AUTO_TIME, 1) == 1
        }) { Settings.Global.putInt(contentResolver, Settings.Global.AUTO_TIME, if (it) 1 else 0) }
        toggle("⌖", "Set time zone automatically", "From your location and network", {
            Settings.Global.getInt(contentResolver, Settings.Global.AUTO_TIME_ZONE, 1) == 1
        }) { Settings.Global.putInt(contentResolver, Settings.Global.AUTO_TIME_ZONE, if (it) 1 else 0) }
        toggle("24", "Use 24-hour format", "13:00 instead of 1:00 PM", { is24() }) {
            Settings.System.putString(contentResolver, Settings.System.TIME_12_24, if (it) "24" else "12")
        }
        val t = object : Runnable { override fun run() { tick(); ticker.postDelayed(this, 1000) } }
        ticker.post(t)
        listen(Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED) { redraw(); tick() }
    }

    // Location ---------------------------------------------------------------

    private fun privacy(root: FrameLayout) = page(root, 4, "Location", "Maps, weather and Find My Device use it. Apps still ask first.") {
        val lm = getSystemService(android.location.LocationManager::class.java)
        val pin = cookie(160, accent, lobes = 4, content = text("⌖", 54f, onAccent, true))
        addView(FrameLayout(context).apply {
            addView(pin, FrameLayout.LayoutParams(dp(160f), dp(160f), Gravity.CENTER))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190f)))
        val sw = Switch(context).apply {
            isChecked = runCatching { lm.isLocationEnabled }.getOrDefault(true)
            thumbTintList = ColorStateList.valueOf(onAccent)
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, 0x55FFFFFF))
            setOnCheckedChangeListener { _, on ->
                runCatching { lm.setLocationEnabledForUser(on, android.os.Process.myUserHandle()) }
                pin.animate().scaleX(if (on) 1f else 0.85f).scaleY(if (on) 1f else 0.85f).alpha(if (on) 1f else 0.5f)
                    .setInterpolator(OvershootInterpolator(2f)).setDuration(320).start()
            }
        }
        addView(card("⌖", "Use location", "Turn it off any time in Quick Settings", end = sw) { sw.toggle() })
        addView(card("✓", "You're in control", "Every app has to ask before it can see where you are"))
    }

    // Screen lock ------------------------------------------------------------

    // back from Android's own lock / fingerprint / face screens: redraw the page in place (a
    // recreate() here used to drop us back on the PIN pad)
    private var lockRoot: FrameLayout? = null
    private val biometric = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        lockRoot?.let { rebuildLock(it) } ?: recreate()
    }

    private fun isSecure() = runCatching {
        getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure
    }.getOrDefault(false)

    // the PIN made (or typed) on this page, kept in memory only while setup runs, so fingerprint
    // and face can be added on our own pages without asking for it again
    // kept in the process (not the activity) so a recreate can't lose it
    private var setPin: String?
        get() = keptPin
        set(v) { keptPin = v }
    private val fpDone get() = runCatching {
        getSystemService(android.hardware.fingerprint.FingerprintManager::class.java)?.hasEnrolledFingerprints() == true
    }.getOrDefault(false)
    private val faceDone get() = runCatching {
        val fm = getSystemService(android.hardware.face.FaceManager::class.java) ?: return@runCatching false
        fm.javaClass.methods.firstOrNull { it.name == "hasEnrolledTemplates" && it.parameterTypes.isEmpty() }
            ?.invoke(fm) as? Boolean ?: false
    }.getOrDefault(false)
    private var bioSession: org.lineageos.setupwizard.util.BitBiometrics.Session? = null

    private fun rebuildLock(root: FrameLayout) { root.removeAllViews(); lock(root) }

    private fun lock(root: FrameLayout) = page(root, 5, "Screen lock",
        if (isSecure()) "Your phone is protected. Add your fingerprint and face for quick unlocks."
        else "Make a PIN to protect your phone. Then add your fingerprint and face.") {
        lockRoot = root
        // once there's a screen lock this page never asks for a PIN again: it shows the
        // fingerprint and face cards (Android asks for the PIN itself if we don't have it)
        if (isSecure()) {
            addView(FrameLayout(context).apply {
                addView(cookie(150, accent, content = text("✓", 54f, onAccent, true)), FrameLayout.LayoutParams(dp(150f), dp(150f), Gravity.CENTER))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180f)))
            if (getSystemService(android.hardware.fingerprint.FingerprintManager::class.java)?.isHardwareDetected == true) {
                addView(card("☝", if (fpDone) "Fingerprint added" else "Add fingerprint",
                    if (fpDone) "Tap to add another finger" else "Unlock with a touch", selected = fpDone) { fingerprintFlow(root) })
            }
            if (org.lineageos.setupwizard.util.BitBiometrics.hasFace(this@BitBloomActivity)) {
                addView(card("☺", if (faceDone) "Face added" else "Add face",
                    if (faceDone) "You're all set" else "Unlock with a look", selected = faceDone) { if (!faceDone) faceFlow(root) })
            }
            return@page
        }
        var first: String? = null
        val entered = StringBuilder()
        val prompt = text("Enter a PIN (at least 4 digits)", 15f, muted).apply { gravity = Gravity.CENTER }
        val dotsRow = LinearLayout(context).apply { gravity = Gravity.CENTER; minimumHeight = dp(40f) }
        addView(prompt)
        addView(dotsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44f)))
        fun drawDots() {
            dotsRow.removeAllViews()
            for (i in entered.indices) dotsRow.addView(View(context).apply {
                background = CookieDrawable(accent, listOf(9, 4, 12, 6)[i % 4])
                scaleX = 0.3f; scaleY = 0.3f
                if (i == entered.length - 1) animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3f)).setDuration(220).start()
                else { scaleX = 1f; scaleY = 1f }
            }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginStart = dp(5f); marginEnd = dp(5f) })
        }
        fun shake() {
            dotsRow.animate().translationX(dp(14f).toFloat()).setDuration(50).withEndAction {
                dotsRow.animate().translationX(-dp(14f).toFloat()).setDuration(70).withEndAction {
                    dotsRow.animate().translationX(0f).setInterpolator(OvershootInterpolator(4f)).setDuration(160).start()
                }.start()
            }.start()
        }
        fun submit() {
            val pin = entered.toString()
            if (pin.length < 4) { shake(); return }
            if (first == null) {
                first = pin; entered.clear(); drawDots(); prompt.text = "Enter it again to confirm"
                return
            }
            if (first != pin) {
                first = null; entered.clear(); drawDots(); shake(); prompt.text = "Didn't match. Make a PIN again"
                return
            }
            val ok = runCatching {
                val utils = com.android.internal.widget.LockPatternUtils(this@BitBloomActivity)
                utils.setLockCredential(
                    com.android.internal.widget.LockscreenCredential.createPin(pin),
                    com.android.internal.widget.LockscreenCredential.createNone(),
                    android.os.UserHandle.myUserId())
            }.getOrDefault(false)
            if (ok) {
                window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                setPin = pin
                rebuildLock(root)
            } else {
                // our own PIN pad couldn't save it: fall back to Android's screen lock setup
                runCatching { biometric.launch(decorateIntent(Intent("com.android.settings.SETUP_LOCK_SCREEN"))) }
            }
        }
        val pad = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(6f), 0, 0) }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓")).forEachIndexed { r, row ->
            pad.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                row.forEachIndexed { c, k ->
                    val fill = when (k) { "✓" -> accent; "⌫" -> 0xFF3A3450.toInt(); else -> tonal }
                    val key = cookie(70, fill, lobes = listOf(9, 12, 4)[(r + c) % 3], spin = false,
                        content = text(k, 24f, if (k == "✓") onAccent else Color.WHITE, true))
                    key.setOnTouchListener { v, e ->
                        when (e.actionMasked) {
                            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.88f).scaleY(0.88f).rotation(8f).setDuration(80).start()
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                v.animate().scaleX(1f).scaleY(1f).rotation(0f).setInterpolator(OvershootInterpolator(3f)).setDuration(240).start()
                        }
                        false
                    }
                    key.setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        when (k) {
                            "⌫" -> if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1)
                            "✓" -> { submit(); return@setOnClickListener }
                            else -> if (entered.length < 16) entered.append(k)
                        }
                        drawDots()
                    }
                    addView(key, LinearLayout.LayoutParams(dp(70f), dp(70f)).apply { marginStart = dp(12f); marginEnd = dp(12f); topMargin = dp(6f) })
                }
            })
        }
        addView(pad)
        addView(pill("Pattern or password instead", false) {
            runCatching { biometric.launch(decorateIntent(Intent("com.android.settings.SETUP_LOCK_SCREEN"))) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
    }

    // Fingerprint and face, on our own pages -----------------------------------

    private fun androidEnroll() {
        runCatching { biometric.launch(decorateIntent(Intent(Settings.ACTION_BIOMETRIC_ENROLL))) }
            .onFailure { toast("You can add them later in Settings › Security") }
    }

    /** A full-screen Bloom overlay for an enrollment, with a Cancel pill up top. */
    private fun enrollScreen(root: FrameLayout, title: String, sub: String, onCancel: () -> Unit): Triple<FrameLayout, TextView, TextView> {
        val over = FrameLayout(this).apply { setBackgroundColor(0xF20E0B16.toInt()); isClickable = true }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24f), dp(18f), dp(24f), 0) }
        head.addView(backButton { onCancel() }, LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { bottomMargin = dp(6f) })
        val t = text(title, 31f, Color.WHITE, true)
        val h = text(sub, 15f, muted).apply { setPadding(0, dp(8f), 0, 0) }
        head.addView(t); head.addView(h)
        over.addView(head, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        over.addView(pill("Cancel", false) { onCancel() }.apply { minHeight = dp(44f); setPadding(dp(18f), 0, dp(18f), 0) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(14f); rightMargin = dp(14f)
            })
        root.addView(over, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        over.alpha = 0f
        over.animate().alpha(1f).setDuration(220).start()
        return Triple(over, t, h)
    }

    private fun celebrate(over: FrameLayout, title: TextView, help: TextView, what: String, onDone: () -> Unit) {
        title.text = "$what added"
        help.text = "Nice. That's all it takes."
        window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        val check = cookie(160, accent, content = text("✓", 60f, onAccent, true))
        over.addView(check, FrameLayout.LayoutParams(dp(160f), dp(160f), Gravity.CENTER))
        check.scaleX = 0.2f; check.scaleY = 0.2f
        check.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(2.5f)).setDuration(600).start()
        over.addView(pill("Done", true) { onDone() }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(24f); rightMargin = dp(24f); bottomMargin = dp(34f)
        })
    }

    private fun fingerprintFlow(root: FrameLayout) {
        runCatching { fingerprintFlowInner(root) }.onFailure {
            android.util.Log.e("BitBloom", "fingerprint page", it)
            bioSession?.cancel(); bioSession = null
            rebuildLock(root); androidEnroll()
        }
    }

    private fun faceFlow(root: FrameLayout) {
        runCatching { faceFlowInner(root) }.onFailure {
            android.util.Log.e("BitBloom", "face page", it)
            bioSession?.cancel(); bioSession = null
            rebuildLock(root); androidEnroll()
        }
    }

    private fun fingerprintFlowInner(root: FrameLayout) {
        val pin = setPin ?: return androidEnroll()
        lateinit var over: FrameLayout
        val close = { bioSession?.cancel(); bioSession = null; root.removeView(over) }
        val (o, title, help) = enrollScreen(root, "Touch the sensor", "Lift and touch again until the flower fills in.") { close() }
        over = o
        val ring = org.lineageos.setupwizard.util.BloomProgressView(this, accent, tonal)
        val loc = org.lineageos.setupwizard.util.BitBiometrics.sensorLocation(this)
        val size = maxOf(dp(220f), ((loc?.third ?: 0f) * 5f).toInt())
        over.addView(ring, FrameLayout.LayoutParams(size, size))
        over.post {
            val at = IntArray(2); over.getLocationOnScreen(at)
            val cx = (loc?.first ?: (over.width / 2f + at[0])) - at[0]
            val cy = (loc?.second ?: (over.height * 0.62f + at[1])) - at[1]
            ring.x = cx - size / 2f
            ring.y = cy - size / 2f
            ring.scaleX = 0.4f; ring.scaleY = 0.4f
            ring.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(1.6f)).setDuration(500).start()
        }
        bioSession = org.lineageos.setupwizard.util.BitBiometrics.enrollFingerprint(this, pin, android.os.UserHandle.myUserId(),
            object : org.lineageos.setupwizard.util.BitBiometrics.Listener {
                override fun onProgress(done: Int, total: Int) {
                    ring.animate().cancel()
                    ring.progress = done / total.toFloat()
                    ring.scaleX = 0.9f; ring.scaleY = 0.9f
                    ring.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3f)).setDuration(260).start()
                    ring.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    help.text = if (done < total / 2) "Keep going. Move your finger a little each time." else "Almost there. Now the edges of your finger."
                }
                override fun onHelp(message: CharSequence) { help.text = message }
                override fun onError(message: CharSequence) {
                    if (bioSession == null && over.parent == null) return
                    close()
                    if (message == "fallback") androidEnroll() else toast(message.toString())
                }
                override fun onFinished() {
                    bioSession = null
                    ring.animate().alpha(0f).setDuration(200).start()
                    celebrate(over, title, help, "Fingerprint") { root.removeView(over); rebuildLock(root) }
                }
            })
        if (bioSession == null) { root.removeView(over); toast("Using Android's fingerprint setup"); androidEnroll() }
    }

    private fun faceFlowInner(root: FrameLayout) {
        val pin = setPin ?: return androidEnroll()
        lateinit var over: FrameLayout
        val close = { bioSession?.cancel(); bioSession = null; root.removeView(over) }
        val (o, title, help) = enrollScreen(root, "Look at the camera", "Slowly move your head in a circle until the flower fills in.") { close() }
        over = o
        val size = dp(300f)
        val ring = org.lineageos.setupwizard.util.BloomProgressView(this, accent, tonal)
        val frame = FrameLayout(this)
        frame.addView(ring, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        val cam = android.view.TextureView(this)
        val camSize = (size * 0.6f).toInt()
        cam.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, out: android.graphics.Outline) {
                out.setPath(org.lineageos.setupwizard.util.BloomShapes.cookiePath(v.width / 2f, v.height / 2f, minOf(v.width, v.height) / 2f, 9, 0.05f))
            }
        }
        cam.clipToOutline = true
        frame.addView(cam, FrameLayout.LayoutParams(camSize, camSize, Gravity.CENTER))
        over.addView(frame, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        val listener = object : org.lineageos.setupwizard.util.BitBiometrics.Listener {
            override fun onProgress(done: Int, total: Int) {
                ring.progress = done / total.toFloat()
                frame.scaleX = 0.96f; frame.scaleY = 0.96f
                frame.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3f)).setDuration(260).start()
            }
            override fun onHelp(message: CharSequence) { help.text = message }
            override fun onError(message: CharSequence) {
                if (bioSession == null && over.parent == null) return
                close()
                if (message == "fallback") androidEnroll() else toast(message.toString())
            }
            override fun onFinished() {
                bioSession = null
                frame.animate().alpha(0f).setDuration(200).start()
                celebrate(over, title, help, "Face") { root.removeView(over); rebuildLock(root) }
            }
        }
        fun start(surface: android.view.Surface?) {
            if (bioSession != null) return
            bioSession = org.lineageos.setupwizard.util.BitBiometrics.enrollFace(this, pin, android.os.UserHandle.myUserId(), surface, listener)
            if (bioSession == null) { root.removeView(over); toast("Using Android's face setup"); androidEnroll() }
        }
        cam.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(640, 480)
                start(android.view.Surface(st))
            }
            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
        }
    }

    // Wi-Fi: once you join a network the page waits 10 seconds (so the connection is really up
    // before the Google page), counting down, then moves on by itself
    private var wifiJoining = false
    private var wifiCountdown: Runnable? = null

    private fun startWifiCountdown(status: TextView, ssid: String) {
        var left = 10
        val r = object : Runnable {
            override fun run() {
                if (left <= 0) {
                    wifiCountdown = null; wifiJoining = false
                    nextAction(RESULT_OK)
                    return
                }
                status.text = "Connected to $ssid · continuing in $left…"
                left--
                ticker.postDelayed(this, 1000)
            }
        }
        wifiCountdown = r
        ticker.post(r)
    }

    private fun cancelWifiCountdown() {
        wifiCountdown?.let { ticker.removeCallbacks(it) }
        wifiCountdown = null
    }

    override fun onNextPressed() {
        when {
            page == "BIT_GOOGLE" -> signIn()
            // still settling: the countdown moves on by itself
            page == "BIT_WIFI" && wifiCountdown != null -> toast("Finishing connecting…")
            else -> super.onNextPressed()
        }
    }

    private val addAccount = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { nextAction(RESULT_OK) }
    private var signingIn = false

    private fun signIn() {
        if (signingIn) return
        signingIn = true
        // Google's own sign-in, the way Settings opens it
        val viaSettings = runCatching {
            addAccount.launch(Intent("android.settings.ADD_ACCOUNT_SETTINGS")
                .putExtra("account_types", arrayOf("com.google"))
                .putExtra("firstRun", true))
        }.isSuccess
        if (viaSettings) return
        runCatching {
            AccountManager.get(this).addAccount("com.google", null, null, null, this, { nextAction(RESULT_OK) }, null)
        }.onFailure {
            android.widget.Toast.makeText(this, "You can sign in later in Settings › Accounts", android.widget.Toast.LENGTH_LONG).show()
            nextAction(RESULT_OK)
        }
    }

    private fun done(root: FrameLayout) {
        keptPin = null // setup is over: forget the PIN
        listOf(Triple(70, 0xFFB69DF8, 9), Triple(50, 0xFFF48FB1, 4), Triple(40, 0xFF7FD8BE, 12), Triple(60, 0xFFFFB26B, 4),
            Triple(34, 0xFF8AB4F8, 9)).forEachIndexed { i, (s, col, lobes) ->
            val v = cookie(s, col.toInt(), lobes)
            root.addView(v, FrameLayout.LayoutParams(dp(s.toFloat()), dp(s.toFloat())).apply {
                leftMargin = dp(listOf(20f, 270f, 60f, 250f, 300f)[i]); topMargin = dp(listOf(120f, 150f, 520f, 500f, 330f)[i])
            })
            v.scaleX = 0f; v.scaleY = 0f
            v.animate().scaleX(1f).scaleY(1f).translationY(-dp(30f).toFloat()).setInterpolator(OvershootInterpolator(2f))
                .setStartDelay(150L + i * 90L).setDuration(700).start()
        }
        val check = cookie(180, accent, content = text("✓", 64f, onAccent, true))
        root.addView(check, FrameLayout.LayoutParams(dp(180f), dp(180f), Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(220f) })
        check.scaleX = 0.2f; check.scaleY = 0.2f
        check.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(2.5f)).setDuration(650).start()
        root.post { root.performHapticFeedback(HapticFeedbackConstants.CONFIRM) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(text("You're all set", 34f, Color.WHITE, true))
        col.addView(text("Welcome to bitDroid.", 15f, muted).apply { setPadding(0, dp(6f), 0, 0) })
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(430f) })
        root.addView(pill("Start using bitDroid", true) { nextAction(RESULT_OK) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(24f); rightMargin = dp(24f); bottomMargin = dp(34f)
        })
    }

    companion object {
        /** The PIN made on the lock page, in memory only until setup ends. */
        private var keptPin: String? = null
    }
}
