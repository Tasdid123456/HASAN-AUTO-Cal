package com.hasan.autocall

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

class MainActivity : AppCompatActivity() {

    companion object {
        private var sRuntime: GeckoRuntime? = null
        private const val PERM_REQ_CODE = 1001
        private const val MESSENGER_URL = "https://www.messenger.com/"
        private const val EXT_LOCATION = "resource://android/assets/messenger_ext/"
        private const val EXT_ID = "hasan.autocall@ext.local"
    }

    private var builtInExtension: WebExtension? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentMicBoost = 4.0f
    private var expandedBoxIndex: Int? = null
    private val boxes = mutableListOf<MessengerBox>()

    private lateinit var rowTop: LinearLayout
    private lateinit var rowBottom: LinearLayout

    data class MessengerBox(
        val index: Int,
        val rootView: View,
        val geckoView: GeckoView,
        val tvBoxId: TextView,
        val tvBoxStatus: TextView,
        val btnBack: TextView,
        val btnForward: TextView,
        val btnReload: TextView,
        val tvUrlBar: TextView,
        val btnKeyLogin: TextView,
        val btnExpand: TextView,
        val btnDesk: TextView,
        val btnZoomOut: TextView,
        val tvZoomLevel: TextView,
        val btnZoomIn: TextView,
        val btnSpk: TextView,
        val btnCall: TextView,
        val btnEnd: TextView,
        val tvBoxFooter: TextView,
        var mainSession: GeckoSession? = null,
        var callSession: GeckoSession? = null,
        val ports: MutableList<WebExtension.Port> = mutableListOf(),
        var speakerOn: Boolean = true,
        var desktopMode: Boolean = true,
        var zoomPercent: Int = 100,
        var currentState: String = "LOGIN"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        rowTop = findViewById(R.id.rowTop)
        rowBottom = findViewById(R.id.rowBottom)

        startTitleAnimation()
        setupLoudSpeakerMode()
        initBoxModels()
        setupTopControls()
        requestRequiredPermissions()
    }

    private fun startTitleAnimation() {
        val tvTitle = findViewById<TextView>(R.id.tvAnimatedTitle)
        tvTitle.post {
            val width = tvTitle.paint.measureText(tvTitle.text.toString()).coerceAtLeast(300f)
            val colors = intArrayOf(
                Color.parseColor("#FF0080"),
                Color.parseColor("#FFD600"),
                Color.parseColor("#00FF88"),
                Color.parseColor("#00E5FF"),
                Color.parseColor("#AA00FF"),
                Color.parseColor("#FF0080")
            )
            val shader = LinearGradient(0f, 0f, width, 0f, colors, null, Shader.TileMode.REPEAT)
            tvTitle.paint.shader = shader
            val matrix = Matrix()

            ValueAnimator.ofFloat(0f, width).apply {
                duration = 2500L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    val dx = anim.animatedValue as Float
                    matrix.setTranslate(dx, 0f)
                    shader.setLocalMatrix(matrix)
                    tvTitle.invalidate()
                }
                start()
            }
        }
    }

    private fun setupLoudSpeakerMode() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.isSpeakerphoneOn = true

            val maxVoice = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, maxVoice, 0)

            val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusic, 0)

            if (loudnessEnhancer == null) {
                loudnessEnhancer = LoudnessEnhancer(0).apply {
                    setTargetGain(1500)
                    enabled = true
                }
            }
        } catch (_: Throwable) {}
    }

    private fun bindBox(index: Int, rootId: Int): MessengerBox {
        val root = findViewById<View>(rootId)
        val box = MessengerBox(
            index = index,
            rootView = root,
            geckoView = root.findViewById(R.id.geckoView),
            tvBoxId = root.findViewById(R.id.tvBoxId),
            tvBoxStatus = root.findViewById(R.id.tvBoxStatus),
            btnBack = root.findViewById(R.id.btnBack),
            btnForward = root.findViewById(R.id.btnForward),
            btnReload = root.findViewById(R.id.btnReload),
            tvUrlBar = root.findViewById(R.id.tvUrlBar),
            btnKeyLogin = root.findViewById(R.id.btnKeyLogin),
            btnExpand = root.findViewById(R.id.btnExpand),
            btnDesk = root.findViewById(R.id.btnDesk),
            btnZoomOut = root.findViewById(R.id.btnZoomOut),
            tvZoomLevel = root.findViewById(R.id.tvZoomLevel),
            btnZoomIn = root.findViewById(R.id.btnZoomIn),
            btnSpk = root.findViewById(R.id.btnSpk),
            btnCall = root.findViewById(R.id.btnCall),
            btnEnd = root.findViewById(R.id.btnEnd),
            tvBoxFooter = root.findViewById(R.id.tvBoxFooter)
        )
        box.tvBoxId.text = "ID $index"
        updateBoxLabels(box)
        return box
    }

    private fun initBoxModels() {
        boxes.add(bindBox(1, R.id.box1))
        boxes.add(bindBox(2, R.id.box2))
        boxes.add(bindBox(3, R.id.box3))
        boxes.add(bindBox(4, R.id.box4))

        boxes.forEach { box ->
            box.btnBack.setOnClickListener { activeSession(box)?.goBack() }
            box.btnForward.setOnClickListener { activeSession(box)?.goForward() }
            box.btnReload.setOnClickListener { activeSession(box)?.reload() }
            box.tvUrlBar.setOnClickListener { activeSession(box)?.loadUri(MESSENGER_URL) }

            box.btnKeyLogin.setOnClickListener {
                val session = activeSession(box)
                if (box.currentState == "LOGIN") {
                    sendToBox(box, JSONObject().apply { put("action", "FOCUS_LOGIN") })
                } else {
                    session?.loadUri("https://www.messenger.com/login/")
                }
                Toast.makeText(this, "ID ${box.index} লগইন পেজ লোড হচ্ছে", Toast.LENGTH_SHORT).show()
            }

            box.btnExpand.setOnClickListener { toggleExpandBox(box.index) }

            box.btnDesk.setOnClickListener {
                box.desktopMode = !box.desktopMode
                activeSession(box)?.let { s ->
                    s.settings.viewportMode = if (box.desktopMode) {
                        GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                    } else {
                        GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                    }
                    s.settings.userAgentMode = if (box.desktopMode) {
                        GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                    } else {
                        GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                    }
                    s.reload()
                }
                if (box.desktopMode) {
                    box.btnDesk.setBackgroundResource(R.drawable.bg_btn_green_outline)
                    box.btnDesk.setTextColor(Color.parseColor("#4ADE80"))
                } else {
                    box.btnDesk.setBackgroundResource(R.drawable.bg_btn_gray_outline)
                    box.btnDesk.setTextColor(Color.parseColor("#94A3B8"))
                }
                updateBoxLabels(box)
            }

            box.btnZoomOut.setOnClickListener {
                box.zoomPercent = (box.zoomPercent - 15).coerceAtLeast(45)
                applyBoxZoom(box)
            }

            box.btnZoomIn.setOnClickListener {
                box.zoomPercent = (box.zoomPercent + 15).coerceAtMost(150)
                applyBoxZoom(box)
            }

            box.btnSpk.setOnClickListener {
                box.speakerOn = !box.speakerOn
                if (box.speakerOn) {
                    setupLoudSpeakerMode()
                    box.btnSpk.text = "🔊"
                    box.btnSpk.setBackgroundResource(R.drawable.bg_btn_green_outline)
                } else {
                    box.btnSpk.text = "🔇"
                    box.btnSpk.setBackgroundResource(R.drawable.bg_btn_red_outline)
                }
                sendToBox(box, JSONObject().apply {
                    put("action", "SET_SPEAKER")
                    put("enabled", box.speakerOn)
                })
            }

            box.btnCall.setOnClickListener {
                setupLoudSpeakerMode()
                sendToBox(box, JSONObject().apply { put("action", "CALL") })
            }

            box.btnEnd.setOnClickListener {
                sendToBox(box, JSONObject().apply { put("action", "END_CALL") })
                restoreMainSessionIfNeeded(box)
            }
        }
    }

    private fun toggleExpandBox(targetIndex: Int) {
        if (expandedBoxIndex == targetIndex) {
            expandedBoxIndex = null
            rowTop.visibility = View.VISIBLE
            rowBottom.visibility = View.VISIBLE
            boxes.forEach {
                it.rootView.visibility = View.VISIBLE
                it.btnExpand.text = "⛶"
            }
        } else {
            expandedBoxIndex = targetIndex
            rowTop.visibility = if (targetIndex <= 2) View.VISIBLE else View.GONE
            rowBottom.visibility = if (targetIndex >= 3) View.VISIBLE else View.GONE
            boxes.forEach {
                if (it.index == targetIndex) {
                    it.rootView.visibility = View.VISIBLE
                    it.btnExpand.text = "✕"
                } else {
                    it.rootView.visibility = View.GONE
                }
            }
        }
    }

    private fun applyBoxZoom(box: MessengerBox) {
        box.tvZoomLevel.text = "${box.zoomPercent}%"
        sendToBox(box, JSONObject().apply {
            put("action", "SET_ZOOM")
            put("zoom", box.zoomPercent / 100.0)
        })
    }

    private fun updateBoxLabels(box: MessengerBox) {
        val modeLabel = if (box.desktopMode) "Desktop" else "Mobile"
        val boostText = String.format("Booster Mic %.1fx", currentMicBoost)

        when (box.currentState) {
            "IN_CALL" -> {
                box.tvBoxStatus.text = "In Call"
                box.tvBoxStatus.setBackgroundResource(R.drawable.bg_pill_status_green)
                box.tvBoxStatus.setTextColor(Color.parseColor("#4ADE80"))
                box.tvBoxFooter.text = "In Call • $boostText"
            }
            "LOGGED_IN" -> {
                box.tvBoxStatus.text = "Ready"
                box.tvBoxStatus.setBackgroundResource(R.drawable.bg_pill_status_green)
                box.tvBoxStatus.setTextColor(Color.parseColor("#4ADE80"))
                box.tvBoxFooter.text = "ID ${box.index} Logged In • $modeLabel"
            }
            else -> {
                box.tvBoxStatus.text = "Login"
                box.tvBoxStatus.setBackgroundResource(R.drawable.bg_pill_status_amber)
                box.tvBoxStatus.setTextColor(Color.parseColor("#FBBF24"))
                box.tvBoxFooter.text = "Isolated ID ${box.index} • Enter Messenger Account"
            }
        }
    }

    private fun setupTopControls() {
        findViewById<Button>(R.id.btnAllCall).setOnClickListener {
            setupLoudSpeakerMode()
            boxes.forEach { box ->
                sendToBox(box, JSONObject().apply { put("action", "CALL") })
            }
            Toast.makeText(this, "4 বক্সে একসাথে কল শুরু হচ্ছে...", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnAllEnd).setOnClickListener {
            boxes.forEach { box ->
                sendToBox(box, JSONObject().apply { put("action", "END_CALL") })
                restoreMainSessionIfNeeded(box)
            }
            Toast.makeText(this, "সব কল কেটে দেওয়া হয়েছে", Toast.LENGTH_SHORT).show()
        }

        val tvMicLevel = findViewById<TextView>(R.id.tvMicLevel)
        val seekMicBoost = findViewById<SeekBar>(R.id.seekMicBoost)
        seekMicBoost.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentMicBoost = 1.0f + (progress / 10.0f)
                tvMicLevel.text = String.format("MIC BOOST: %.1fx", currentMicBoost)
                boxes.forEach { box ->
                    sendToBox(box, JSONObject().apply {
                        put("action", "SET_MIC_BOOST")
                        put("gain", currentMicBoost.toDouble())
                    })
                    updateBoxLabels(box)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun requestRequiredPermissions() {
        val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            initGeckoRuntimeAndSessions()
        } else {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERM_REQ_CODE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERM_REQ_CODE) {
            initGeckoRuntimeAndSessions()
        }
    }

    private fun initGeckoRuntimeAndSessions() {
        if (sRuntime == null) {
            val blockingSettings = ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.NONE)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.NONE)
                .build()

            val runtimeSettings = GeckoRuntimeSettings.Builder()
                .contentBlocking(blockingSettings)
                .javaScriptEnabled(true)
                .forceUserScalableEnabled(true)
                .build()
            sRuntime = GeckoRuntime.create(applicationContext, runtimeSettings)
        }
        val runtime = sRuntime ?: return

        runtime.webExtensionController
            .ensureBuiltIn(EXT_LOCATION, EXT_ID)
            .accept(
                { ext ->
                    builtInExtension = ext
                    runOnUiThread { startAllFourBoxes(runtime) }
                },
                { _ ->
                    runOnUiThread { startAllFourBoxes(runtime) }
                }
            )
    }

    private fun startAllFourBoxes(runtime: GeckoRuntime) {
        boxes.forEach { box ->
            if (box.mainSession == null) {
                val session = createBoxSession(box)
                session.open(runtime)
                box.mainSession = session
                box.geckoView.setSession(session)
                session.loadUri(MESSENGER_URL)
            }
        }
    }

    private fun createBoxSession(box: MessengerBox): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .contextId("hasan_box_${box.index}")
            .userAgentMode(
                if (box.desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .viewportMode(
                if (box.desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .build()

        val session = GeckoSession(settings)

        builtInExtension?.let { ext ->
            session.webExtensionController.setMessageDelegate(
                ext,
                object : WebExtension.MessageDelegate {
                    override fun onConnect(port: WebExtension.Port) {
                        box.ports.add(port)
                        port.postMessage(JSONObject().apply {
                            put("action", "SET_MIC_BOOST")
                            put("gain", currentMicBoost.toDouble())
                        })
                        port.postMessage(JSONObject().apply {
                            put("action", "SET_SPEAKER")
                            put("enabled", box.speakerOn)
                        })
                        port.postMessage(JSONObject().apply {
                            put("action", "SET_ZOOM")
                            put("zoom", box.zoomPercent / 100.0)
                        })
                        port.setDelegate(object : WebExtension.PortDelegate {
                            override fun onPortMessage(message: Any, p: WebExtension.Port) {
                                if (message is JSONObject) {
                                    val status = message.optString("status", "")
                                    if (status.isNotEmpty() && status != box.currentState) {
                                        box.currentState = status
                                        runOnUiThread { updateBoxLabels(box) }
                                    }
                                }
                            }
                            override fun onDisconnect(p: WebExtension.Port) {
                                box.ports.remove(p)
                            }
                        })
                    }
                },
                "browser"
            )
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                s: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback
            ) {
                callback.grant()
            }

            override fun onContentPermissionRequest(
                s: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                return GeckoResult.fromValue(
                    GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                )
            }

            override fun onMediaPermissionRequest(
                s: GeckoSession,
                uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback
            ) {
                callback.grant(video?.firstOrNull(), audio?.firstOrNull())
            }
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                s: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank()) {
                    runOnUiThread { box.tvUrlBar.text = url }
                }
            }

            override fun onLoadRequest(
                s: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val u = request.uri.lowercase()
                return if (u.startsWith("intent:") ||
                    u.startsWith("fb-messenger:") ||
                    u.startsWith("fb:") ||
                    u.startsWith("market:")
                ) {
                    GeckoResult.deny()
                } else {
                    GeckoResult.allow()
                }
            }

            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                val popupSession = createBoxSession(box)
                box.callSession = popupSession
                box.geckoView.releaseSession()
                box.geckoView.setSession(popupSession)
                return GeckoResult.fromValue(popupSession)
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(s: GeckoSession) {
                if (s == box.callSession) {
                    restoreMainSessionIfNeeded(box)
                }
            }
        }

        return session
    }

    private fun activeSession(box: MessengerBox): GeckoSession? {
        return box.callSession ?: box.mainSession
    }

    private fun restoreMainSessionIfNeeded(box: MessengerBox) {
        val activeCall = box.callSession ?: return
        val main = box.mainSession ?: return
        box.callSession = null
        box.geckoView.releaseSession()
        box.geckoView.setSession(main)
        activeCall.close()
    }

    private fun sendToBox(box: MessengerBox, payload: JSONObject) {
        box.ports.toList().forEach { port ->
            try {
                port.postMessage(payload)
            } catch (_: Throwable) {
                box.ports.remove(port)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            loudnessEnhancer?.release()
        } catch (_: Throwable) {}
        boxes.forEach { box ->
            box.geckoView.releaseSession()
            box.callSession?.close()
            box.mainSession?.close()
        }
    }
}
