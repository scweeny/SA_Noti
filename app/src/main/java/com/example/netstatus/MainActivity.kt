package com.example.netstatus

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val phoneGranted = permissions[Manifest.permission.READ_PHONE_STATE] == true
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.POST_NOTIFICATIONS] == true
        } else {
            true
        }

        if (phoneGranted && notifGranted) {
            startMonitorService()
        } else {
            Toast.makeText(this, "전화 상태 및 알림 권한이 필요합니다.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 64, 64, 64)
        }

        val startButton = Button(this).apply {
            text = "상단바 표시 시작"
            setOnClickListener { checkPermissionsAndStart() }
        }

        val stopButton = Button(this).apply {
            text = "표시 중지"
            setOnClickListener {
                // 자동 실행 해제 저장 후 서비스 중지
                BootReceiver.setEnabled(this@MainActivity, false)
                stopService(Intent(this@MainActivity, NetworkMonitorService::class.java))
                Toast.makeText(this@MainActivity, "표시를 중지했습니다.", Toast.LENGTH_SHORT).show()
            }
        }

        layout.addView(startButton)
        layout.addView(stopButton)
        setContentView(layout)
    }

    private fun checkPermissionsAndStart() {
        val neededPermissions = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            neededPermissions.add(Manifest.permission.READ_PHONE_STATE)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            neededPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (neededPermissions.isEmpty()) {
            startMonitorService()
        } else {
            permissionLauncher.launch(neededPermissions.toTypedArray())
        }
    }

    private fun startMonitorService() {
        // 재부팅 시 자동 실행 활성화 저장
        BootReceiver.setEnabled(this, true)
        val intent = Intent(this, NetworkMonitorService::class.java)
        ContextCompat.startForegroundService(this, intent)
        Toast.makeText(this, "상단바에 네트워크 모드가 표시됩니다.", Toast.LENGTH_SHORT).show()
    }
}
