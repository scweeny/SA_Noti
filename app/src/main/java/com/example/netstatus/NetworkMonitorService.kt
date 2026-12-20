package com.example.netstatus

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.IconCompat

class NetworkMonitorService : Service() {

    companion object {
        private const val CHANNEL_ID = "net_status_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var notificationManager: NotificationManager
    private var telephonyCallback: TelephonyCallback? = null
    private var lastLabel: String? = null

    override fun onCreate() {
        super.onCreate()
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 서비스 시작 즉시 알림 표시 (Android 14+ foregroundServiceType 대응)
        val initialNotification = buildNotification("...")
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotification, serviceType)

        startListening()
        return START_STICKY
    }

    private fun startListening() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            updateStatus("ERR")
            return
        }

        if (telephonyCallback != null) return

        val callback = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                val label = resolveNetworkLabel(telephonyDisplayInfo)
                updateStatus(label)
            }
        }

        telephonyCallback = callback
        telephonyManager.registerTelephonyCallback(mainExecutor, callback)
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
        // 상태가 바뀔 때만 알림 갱신 (배터리 절약)
        if (label == lastLabel) return
        lastLabel = label
        notificationManager.notify(NOTIFICATION_ID, buildNotification(label))
    }

    private fun buildNotification(label: String): Notification {
        val iconBitmap = createTextBitmap(label)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(IconCompat.createWithBitmap(iconBitmap))
            .setContentTitle("네트워크 모드: $label")
            .setContentText("실시간 감지 중")
            .setOngoing(true)          // 스와이프로 지워지지 않게 고정
            .setSilent(true)           // 소리 및 진동 없음
            .setOnlyAlertOnce(true)
            .setShowWhen(false)        // 알림창에 시간 표시 숨김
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
            // 글자 수에 맞춰 크기 조절
            textSize = if (text.length <= 2) 66f else 48f
        }

        // 세로 중앙 정렬 계산
        val fontMetrics = paint.fontMetrics
        val x = size / 2f
        val y = size / 2f - (fontMetrics.ascent + fontMetrics.descent) / 2f

        canvas.drawText(text, x, y, paint)
        return bitmap
    }

    private fun createNotificationChannel() {
        // IMPORTANCE_LOW: 소리/팝업은 없지만 상단바 아이콘은 표시됨 (MIN을 쓰면 상단바에서 숨겨짐)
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
        telephonyCallback?.let {
            telephonyManager.unregisterTelephonyCallback(it)
        }
        telephonyCallback = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
