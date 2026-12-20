package com.example.netstatus

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat

class NetworkMonitorService : Service() {

    companion object {
        private const val CHANNEL_ID = "net_status_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var powerManager: PowerManager

    private var telephonyCallback: TelephonyCallback? = null
    private var lastLabel: String? = null

    // 1. 아이콘 캐시: 라벨별로 최초 1회만 비트맵 생성 후 재사용
    private val iconCache = mutableMapOf<String, IconCompat>()

    // 2. 화면 켜짐/꺼짐 감지 리시버
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> stopListening()
                Intent.ACTION_SCREEN_ON -> startListening()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        createNotificationChannel()

        // 화면 ON/OFF 리시버 등록
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialLabel = lastLabel ?: "..."
        val initialNotification = buildNotification(initialLabel)

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotification, serviceType)

        // 현재 화면이 켜져 있을 때만 감지 시작
        if (powerManager.isInteractive) {
            startListening()
        }

        return START_STICKY
    }

    private fun startListening() {
        if (telephonyCallback != null) return

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            updateStatus("ERR")
            return
        }

        val callback = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                val label = resolveNetworkLabel(telephonyDisplayInfo)
                updateStatus(label)
            }
        }

        telephonyCallback = callback
        telephonyManager.registerTelephonyCallback(mainExecutor, callback)
    }

    private fun stopListening() {
        telephonyCallback?.let {
            telephonyManager.unregisterTelephonyCallback(it)
        }
        telephonyCallback = null
    }

    /**
     * LTE / 5G NSA / 5G SA 판별 로직
     */
    private fun resolveNetworkLabel(info: TelephonyDisplayInfo): String {
        val networkType = info.networkType
        val overrideType = info.overrideNetworkType

        return when {
            // 순수 5G (Standalone)
            networkType == TelephonyManager.NETWORK_TYPE_NR -> "SA"

            // LTE 앵커 기반 5G (Non-Standalone)
            networkType == TelephonyManager.NETWORK_TYPE_LTE && (
                overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
                overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED
            ) -> "NSA"

            // 일반 LTE / LTE-A
            networkType == TelephonyManager.NETWORK_TYPE_LTE -> "LTE"

            // 그 외 (3G, 서비스 없음 등)
            else -> "---"
        }
    }

    private fun updateStatus(label: String) {
        // 상태가 실제로 바뀔 때만 알림 갱신
        if (label == lastLabel) return
        lastLabel = label
        notificationManager.notify(NOTIFICATION_ID, buildNotification(label))
    }

    private fun buildNotification(label: String): Notification {
        // 캐시에 있으면 바로 꺼내 쓰고, 없을 때만 비트맵 생성
        val icon = iconCache.getOrPut(label) {
            IconCompat.createWithBitmap(createTextBitmap(label))
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle("네트워크 모드: $label")
            .setContentText("실시간 감지 중")
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }

    /**
     * 상태바 아이콘용 텍스트 비트맵 생성 (투명 배경 + 흰색 글씨)
     */
    private fun createTextBitmap(text: String): Bitmap {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (text.length <= 2) 66f else 48f
        }

        val fontMetrics = paint.fontMetrics
        val x = size / 2f
        val y = size / 2f - (fontMetrics.ascent + fontMetrics.descent) / 2f

        canvas.drawText(text, x, y, paint)
        return bitmap
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "네트워크 상태 표시",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopListening()
        unregisterReceiver(screenReceiver)
        iconCache.clear()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
