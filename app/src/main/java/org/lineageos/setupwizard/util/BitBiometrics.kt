/*
 * SPDX-FileCopyrightText: bitDroid
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.hardware.face.FaceManager
import android.hardware.fingerprint.FingerprintManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.View
import com.android.internal.widget.LockPatternUtils
import com.android.internal.widget.LockscreenCredential
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * bitDroid setup: fingerprint and face enrollment driven straight from our own pages, the same
 * way Settings does it (PIN -> Gatekeeper token -> challenge -> enroll). Android changes these
 * hidden calls between versions, so every one of them is found by reflection; if anything doesn't
 * line up the caller gets false back and falls back to Android's own enrollment screens.
 */
object BitBiometrics {
    private const val TAG = "BitBiometrics"
    private val main = Handler(Looper.getMainLooper())

    interface Listener {
        fun onProgress(done: Int, total: Int)
        fun onHelp(message: CharSequence)
        fun onError(message: CharSequence)
        fun onFinished()
    }

    /** One running enrollment: cancel() stops it and cleans up. */
    class Session internal constructor(private val cleanup: () -> Unit) {
        internal val signal = CancellationSignal()
        fun cancel() { runCatching { signal.cancel() }; cleanup() }
    }

    // ---------------------------------------------------------------- Gatekeeper

    private fun gkHandle(ctx: Context, pin: String, userId: Int): Long? = runCatching {
        val lpu = LockPatternUtils(ctx)
        val flag = LockPatternUtils::class.java.getField("VERIFY_FLAG_REQUEST_GK_PW_HANDLE").getInt(null)
        val verify = LockPatternUtils::class.java.methods.first {
            it.name == "verifyCredential" && it.parameterTypes.size == 3 &&
                it.parameterTypes[0] == LockscreenCredential::class.java
        }
        val resp = verify.invoke(lpu, LockscreenCredential.createPin(pin), userId, flag) ?: return null
        val matched = resp.javaClass.getMethod("isMatched").invoke(resp) as Boolean
        if (!matched) return null
        resp.javaClass.getMethod("getGatekeeperPasswordHandle").invoke(resp) as Long
    }.onFailure { Log.w(TAG, "gk handle", it) }.getOrNull()

    private fun hat(ctx: Context, handle: Long, challenge: Long, userId: Int): ByteArray? = runCatching {
        val lpu = LockPatternUtils(ctx)
        val m = LockPatternUtils::class.java.methods.first { it.name == "verifyGatekeeperPasswordHandle" }
        val resp = m.invoke(lpu, handle, challenge, userId) ?: return null
        resp.javaClass.getMethod("getGatekeeperHAT").invoke(resp) as ByteArray?
    }.onFailure { Log.w(TAG, "hat", it) }.getOrNull()

    private fun dropHandle(ctx: Context, handle: Long) {
        runCatching {
            LockPatternUtils::class.java.methods.first { it.name == "removeGatekeeperPasswordHandle" }
                .invoke(LockPatternUtils(ctx), handle)
        }
    }

    // ---------------------------------------------------------------- shared helpers

    private fun firstSensorId(mgr: Any): Int = runCatching {
        val list = mgr.javaClass.getMethod("getSensorPropertiesInternal").invoke(mgr) as List<*>
        val p = list.firstOrNull() ?: return 0
        p.javaClass.getField("sensorId").getInt(p)
    }.getOrDefault(0)

    /** generateChallenge(sensorId, userId, callback) with a proxied callback interface. */
    private fun challenge(mgr: Any, sensorId: Int, userId: Int, onChallenge: (Long) -> Unit): Boolean = runCatching {
        val m: Method = mgr.javaClass.methods.first {
            it.name == "generateChallenge" && it.parameterTypes.size == 3 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType && it.parameterTypes[1] == Int::class.javaPrimitiveType
        }
        val cbType = m.parameterTypes[2]
        val cb = Proxy.newProxyInstance(cbType.classLoader, arrayOf(cbType)) { proxy, method, args ->
            when (method.name) {
                "onChallengeGenerated" -> {
                    val ch = args?.lastOrNull() as? Long
                    if (ch != null) main.post { onChallenge(ch) }
                    null
                }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "BitChallengeCallback"
                else -> null
            }
        }
        m.invoke(mgr, sensorId, userId, cb)
        true
    }.onFailure { Log.w(TAG, "challenge", it) }.getOrDefault(false)

    private fun revoke(mgr: Any, sensorId: Int, userId: Int, challenge: Long) {
        runCatching {
            val m = mgr.javaClass.methods.firstOrNull { it.name == "revokeChallenge" && it.parameterTypes.size == 3 }
            m?.invoke(mgr, sensorId, userId, challenge)
        }
    }

    /** Builds the options object newer Android versions want (FingerprintEnrollOptions etc). */
    private fun options(type: Class<*>): Any? = runCatching {
        val b = Class.forName(type.name + "\$Builder").getDeclaredConstructor().newInstance()
        b.javaClass.getMethod("build").invoke(b)
    }.getOrNull()

    // ---------------------------------------------------------------- fingerprint

    /** Where the under-display sensor is, in screen pixels: x, y, radius (null if unknown). */
    fun sensorLocation(ctx: Context): Triple<Float, Float, Float>? = runCatching {
        val fpm = ctx.getSystemService(FingerprintManager::class.java) ?: return null
        val list = fpm.javaClass.getMethod("getSensorPropertiesInternal").invoke(fpm) as List<*>
        val p = list.firstOrNull() ?: return null
        val loc = p.javaClass.getMethod("getLocation").invoke(p)
        val x = loc.javaClass.getField("sensorLocationX").getInt(loc).toFloat()
        val y = loc.javaClass.getField("sensorLocationY").getInt(loc).toFloat()
        val r = loc.javaClass.getField("sensorRadius").getInt(loc).toFloat()
        if (x <= 0f || y <= 0f) null else Triple(x, y, r)
    }.getOrNull()

    fun enrollFingerprint(ctx: Context, pin: String, userId: Int, l: Listener): Session? {
        val fpm = ctx.getSystemService(FingerprintManager::class.java) ?: return null
        val handle = gkHandle(ctx, pin, userId) ?: return null
        val sensorId = firstSensorId(fpm)
        var ch = 0L
        val session = Session {
            dropHandle(ctx, handle)
            revoke(fpm, sensorId, userId, ch)
        }
        var total = 0
        val callback = object : FingerprintManager.EnrollmentCallback() {
            override fun onEnrollmentError(errMsgId: Int, errString: CharSequence?) {
                main.post { l.onError(errString ?: "Couldn't add your fingerprint") }
            }
            override fun onEnrollmentHelp(helpMsgId: Int, helpString: CharSequence?) {
                if (!helpString.isNullOrBlank()) main.post { l.onHelp(helpString) }
            }
            override fun onEnrollmentProgress(remaining: Int) {
                if (total == 0) total = remaining + 1
                main.post {
                    l.onProgress((total - remaining).coerceAtLeast(0), total)
                    if (remaining == 0) { session.cancel(); l.onFinished() }
                }
            }
        }
        val started = challenge(fpm, sensorId, userId) { c ->
            ch = c
            val token = hat(ctx, handle, c, userId)
            if (token == null) { l.onError("Couldn't start. Try again."); return@challenge }
            val ok = runCatching {
                val m = fpm.javaClass.methods.first {
                    it.name == "enroll" && it.parameterTypes.firstOrNull() == ByteArray::class.java
                }
                val reason = runCatching { FingerprintManager::class.java.getField("ENROLL_ENROLL").getInt(null) }.getOrDefault(2)
                var ints = 0
                val args = m.parameterTypes.map { t ->
                    when {
                        t == ByteArray::class.java -> token
                        t == CancellationSignal::class.java -> session.signal
                        t == Int::class.javaPrimitiveType -> if (ints++ == 0) userId else reason
                        t.isInstance(callback) -> callback
                        t == Boolean::class.javaPrimitiveType -> false
                        else -> options(t)
                    }
                }
                m.invoke(fpm, *args.toTypedArray())
                true
            }.onFailure { Log.w(TAG, "fp enroll", it) }.getOrDefault(false)
            if (!ok) l.onError("fallback")
        }
        if (!started) { session.cancel(); return null }
        return session
    }

    // ---------------------------------------------------------------- face

    fun hasFace(ctx: Context): Boolean = runCatching {
        val fm = ctx.getSystemService(FaceManager::class.java) ?: return false
        (fm.javaClass.getMethod("getSensorPropertiesInternal").invoke(fm) as List<*>).isNotEmpty()
    }.getOrDefault(false)

    fun enrollFace(ctx: Context, pin: String, userId: Int, preview: Surface?, l: Listener): Session? {
        val fm = ctx.getSystemService(FaceManager::class.java) ?: return null
        val handle = gkHandle(ctx, pin, userId) ?: return null
        val sensorId = firstSensorId(fm)
        var ch = 0L
        val session = Session {
            dropHandle(ctx, handle)
            revoke(fm, sensorId, userId, ch)
        }
        var total = 0
        val callback = object : FaceManager.EnrollmentCallback() {
            override fun onEnrollmentError(errMsgId: Int, errString: CharSequence?) {
                main.post { l.onError(errString ?: "Couldn't add your face") }
            }
            override fun onEnrollmentHelp(helpMsgId: Int, helpString: CharSequence?) {
                if (!helpString.isNullOrBlank()) main.post { l.onHelp(helpString) }
            }
            override fun onEnrollmentProgress(remaining: Int) {
                if (total == 0) total = remaining + 1
                main.post {
                    l.onProgress((total - remaining).coerceAtLeast(0), total)
                    if (remaining == 0) { session.cancel(); l.onFinished() }
                }
            }
        }
        val started = challenge(fm, sensorId, userId) { c ->
            ch = c
            val token = hat(ctx, handle, c, userId)
            if (token == null) { l.onError("Couldn't start. Try again."); return@challenge }
            val ok = runCatching {
                val m = fm.javaClass.methods.filter { it.name == "enroll" && ByteArray::class.java in it.parameterTypes }
                    .maxBy { it.parameterTypes.size }
                val args = m.parameterTypes.map { t ->
                    when {
                        t == ByteArray::class.java -> token
                        t == CancellationSignal::class.java -> session.signal
                        t == Int::class.javaPrimitiveType -> userId
                        t == IntArray::class.java -> IntArray(0)
                        t == Surface::class.java -> preview
                        t.isInstance(callback) -> callback
                        t == Boolean::class.javaPrimitiveType -> false
                        else -> options(t)
                    }
                }
                m.invoke(fm, *args.toTypedArray())
                true
            }.onFailure { Log.w(TAG, "face enroll", it) }.getOrDefault(false)
            if (!ok) l.onError("fallback")
        }
        if (!started) { session.cancel(); return null }
        return session
    }
}

/**
 * The enrollment flower: a big cookie outline whose petals fill in with the accent, one wedge
 * per successful touch, with a soft breathing glow while it waits.
 */
class BloomProgressView(context: Context, private val fill: Int, private val track: Int) : View(context) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var lobes = 12
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val arc = RectF()

    override fun onDraw(c: Canvas) {
        val r = minOf(width, height) / 2f * 0.96f
        val cx = width / 2f
        val cy = height / 2f
        val path = BloomShapes.cookiePath(cx, cy, r, lobes, 0.06f)
        paint.style = Paint.Style.FILL
        paint.color = track
        c.drawPath(path, paint)
        if (progress > 0f) {
            clip.reset()
            arc.set(cx - r * 1.5f, cy - r * 1.5f, cx + r * 1.5f, cy + r * 1.5f)
            clip.moveTo(cx, cy)
            clip.arcTo(arc, -90f, 360f * progress)
            clip.close()
            c.save()
            c.clipPath(clip)
            paint.color = fill
            c.drawPath(path, paint)
            c.restore()
        }
        // the middle stays clear so the sensor (or your face) shows through
        paint.color = 0xFF141020.toInt()
        c.drawPath(BloomShapes.cookiePath(cx, cy, r * 0.62f, 9, 0.05f), paint)
    }
}
