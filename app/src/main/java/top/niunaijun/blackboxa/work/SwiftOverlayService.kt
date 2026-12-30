package top.niunaijun.blackboxa.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import top.niunaijun.blackbox.core.NovaMenuNative
import top.niunaijun.blackboxa.R
import kotlin.math.abs

/**
 * Floating ImGui overlay service for Work Profile games.
 * Runs in the host process via TYPE_APPLICATION_OVERLAY with zero injection into the game:
 * - Minimized state: compact draggable "Swift" pill that never blocks game touches.
 * - Expanded state: transparent GLES 3 TextureView driven by NovaMenuNative.nativeStartFallback().
 */
class SwiftOverlayService : Service() {

    companion object {
        private const val TAG = "SwiftOverlayService"
        private const val CHANNEL_ID = "swift_work_overlay"
        private const val NOTIF_ID = 4201
        const val ACTION_START = "top.niunaijun.blackbox.overlay.START"
        const val ACTION_STOP = "top.niunaijun.blackbox.overlay.STOP"
        const val ACTION_TOGGLE = "top.niunaijun.blackbox.overlay.TOGGLE"
        const val EXTRA_TARGET_PKG = "target_pkg"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, targetPkg: String = "") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                return
            }
            val intent = Intent(context, SwiftOverlayService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TARGET_PKG, targetPkg)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                Log.e(TAG, "Failed to start SwiftOverlayService: ${it.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, SwiftOverlayService::class.java))
            }
        }
    }

    private var windowManager: WindowManager? = null
    private var pillView: View? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var panelView: FrameLayout? = null
    private var textureView: TextureView? = null
    private var fallbackSurface: Surface? = null
    private var panelExpanded = false
    private var activeTargetPkg: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
        startForegroundCompat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                if (pillView == null) {
                    attachFloatingPill()
                }
                setPanelExpanded(!panelExpanded)
                return START_STICKY
            }
            else -> {
                activeTargetPkg = intent?.getStringExtra(EXTRA_TARGET_PKG).orEmpty()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (pillView == null) {
                    attachFloatingPill()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        detachImGuiPanel()
        detachFloatingPill()
        super.onDestroy()
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun attachFloatingPill() {
        val wm = windowManager ?: return
        val dp = resources.displayMetrics.density
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        val pill = TextView(this).apply {
            text = "⚡ Swift"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60F172A"))
                cornerRadius = 999f
                setStroke((1.5f * dp).toInt(), Color.parseColor("#FF38BDF8"))
            }
            elevation = 8 * dp
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * dp).toInt()
            y = (140 * dp).toInt()
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false

        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        dragged = true
                        lp.x = startX + dx
                        lp.y = startY + dy
                        runCatching { wm.updateViewLayout(pill, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        setPanelExpanded(!panelExpanded)
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(pill, lp)
            pillView = pill
            pillParams = lp
        }.onFailure {
            Log.e(TAG, "Failed adding floating pill: ${it.message}")
            stopSelf()
        }
    }

    private fun detachFloatingPill() {
        val v = pillView ?: return
        pillView = null
        pillParams = null
        runCatching { windowManager?.removeViewImmediate(v) }
    }

    private fun setPanelExpanded(expand: Boolean) {
        if (panelExpanded == expand) return
        if (expand) {
            attachImGuiPanel()
        } else {
            detachImGuiPanel()
        }
    }

    private fun attachImGuiPanel() {
        val wm = windowManager ?: return
        if (!NovaMenuNative.ensureLoaded()) {
            Log.w(TAG, "NovaMenuNative failed to load")
            return
        }
        val dp = resources.displayMetrics.density
        val container = FrameLayout(this)

        val tv = TextureView(this).apply {
            isOpaque = false
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    stopFallbackSurface()
                    val surface = Surface(st)
                    fallbackSurface = surface
                    NovaMenuNative.nativeStartFallback(surface)
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    stopFallbackSurface()
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            setOnTouchListener { v, event ->
                dispatchImGuiTouch(v, event)
                true
            }
        }

        container.addView(
            tv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val controlsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60F172A"))
                cornerRadius = 999f
                setStroke((1 * dp).toInt(), Color.parseColor("#FF334155"))
            }
        }

        val hideBtn = TextView(this).apply {
            text = "Hide"
            setTextColor(Color.parseColor("#FF38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener { setPanelExpanded(false) }
        }
        val stopBtn = TextView(this).apply {
            text = "Close"
            setTextColor(Color.parseColor("#FFFB7185"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener { stopSelf() }
        }
        controlsBar.addView(hideBtn)
        controlsBar.addView(stopBtn)

        val barLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = (52 * dp).toInt()
            rightMargin = (16 * dp).toInt()
        }
        container.addView(controlsBar, barLp)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        runCatching {
            wm.addView(container, lp)
            panelView = container
            textureView = tv
            panelExpanded = true
            pillView?.visibility = View.GONE
        }.onFailure {
            Log.e(TAG, "Failed adding ImGui overlay panel: ${it.message}")
        }
    }

    private fun detachImGuiPanel() {
        stopFallbackSurface()
        val panel = panelView
        panelView = null
        textureView = null
        panelExpanded = false
        if (panel != null) {
            runCatching { windowManager?.removeViewImmediate(panel) }
        }
        pillView?.visibility = View.VISIBLE
    }

    private fun stopFallbackSurface() {
        if (NovaMenuNative.isLoaded()) {
            runCatching { NovaMenuNative.nativeStopFallback() }
        }
        fallbackSurface?.let {
            runCatching { it.release() }
        }
        fallbackSurface = null
    }

    private fun dispatchImGuiTouch(view: View, event: MotionEvent) {
        if (!NovaMenuNative.isLoaded()) return
        var scaleX = 1f
        var scaleY = 1f
        val size = runCatching { NovaMenuNative.nativeGetSurfaceSize() }.getOrNull()
        if (size != null && size.size == 2 && size[0] > 0 && size[1] > 0 && view.width > 0 && view.height > 0) {
            scaleX = size[0].toFloat() / view.width.toFloat()
            scaleY = size[1].toFloat() / view.height.toFloat()
        }
        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                NovaMenuNative.nativeOnTouchEvent(
                    action,
                    event.getPointerId(idx),
                    event.getX(idx) * scaleX,
                    event.getY(idx) * scaleY
                )
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    NovaMenuNative.nativeOnTouchEvent(
                        MotionEvent.ACTION_MOVE,
                        event.getPointerId(i),
                        event.getX(i) * scaleX,
                        event.getY(i) * scaleY
                    )
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                NovaMenuNative.nativeOnTouchEvent(MotionEvent.ACTION_CANCEL, 0, 0f, 0f)
            }
        }
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Swift Floating ImGui Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }

        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val togglePi = PendingIntent.getService(
            this,
            1,
            Intent(this, SwiftOverlayService::class.java).setAction(ACTION_TOGGLE),
            piFlags
        )
        val stopPi = PendingIntent.getService(
            this,
            2,
            Intent(this, SwiftOverlayService::class.java).setAction(ACTION_STOP),
            piFlags
        )

        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Swift ImGui Overlay Active")
            .setContentText("Tap floating ⚡ Swift pill or here to toggle menu")
            .setOngoing(true)
            .setContentIntent(togglePi)
            .addAction(0, "Toggle Menu", togglePi)
            .addAction(0, "Stop", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }
}
