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
            else -> done(root)
        }
    }

    override fun onDestroy() {
        spinners.forEach { it.cancel() }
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

    private fun dots(index: Int, count: Int = 6) = LinearLayout(this).apply {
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
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24f), dp(64f), dp(24f), 0) }
        col.addView(text(title, 31f, Color.WHITE, true))
        col.addView(text(sub, 15f, muted).apply { setPadding(0, dp(8f), 0, dp(16f)) })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.build()
        col.addView(ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(dots(index), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20f)).apply { topMargin = dp(10f) })
        val row = LinearLayout(this).apply { setPadding(0, dp(12f), 0, dp(30f)) }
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

    private fun yours(root: FrameLayout) = page(root, 1, "Make it yours", "Pick a color and a mode. Everything follows them.") {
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

    private fun home(root: FrameLayout) = page(root, 2, "Your home", "Bloom 2 is ready. A few things to try:") {
        addView(card("↑", "Swipe up", "Open the app library"))
        addView(card("✋", "Hold an app", "Peek inside without opening it"))
        addView(card("↓", "Swipe down on an app", "See its notifications"))
        addView(card("●", "Tap the island", "Music, downloads and timers open right there"))
        addView(card("⚡", "Plug in", "A ring fills up around the camera"))
    }

    private fun features(root: FrameLayout) = page(root, 3, "The good stuff", "All on. Change any of it later in bitDroid enhancements.") {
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

    private fun google(root: FrameLayout) = page(root, 4, "Google account", "Sign in for the Play Store, or do it later in Settings.", next = "Sign in") {
        addView(card("G", "Play Store and Google apps", "Sign in now to start downloading apps"))
        addView(card("☁", "Your stuff stays on the phone", "Contacts and photos only sync if you want them to"))
        // "Sign in" opens Google's own sign-in, then comes back to the next page
    }

    override fun onNextPressed() {
        if (page == "BIT_GOOGLE") signIn() else super.onNextPressed()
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
}
