package com.autoplan.ai

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.ActivityPermissionGateBinding
import com.autoplan.ai.util.PermissionHelper

class PermissionGateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionGateBinding

    private val locationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissionStates() }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPermissionStates() }

    private val calendarLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissionStates() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (PermissionHelper.hasAllRequiredPermissions(this)) {
            proceedNext()
            return
        }

        binding = ActivityPermissionGateBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnPermLocation.setOnClickListener {
            locationLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }

        binding.btnPermNotification.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.btnPermListener.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        binding.btnPermExactAlarm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }

        binding.btnPermCalendar.setOnClickListener {
            calendarLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR
                )
            )
        }

        binding.btnStartApp.setOnClickListener {
            if (PermissionHelper.hasAllRequiredPermissions(this)) {
                proceedNext()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (PermissionHelper.hasAllRequiredPermissions(this)) {
            proceedNext()
            return
        }
        if (::binding.isInitialized) {
            refreshPermissionStates()
        }
    }

    private fun refreshPermissionStates() {
        val loc = PermissionHelper.hasLocationPermission(this)
        val noti = PermissionHelper.hasPostNotificationPermission(this)
        val listener = PermissionHelper.hasNotificationListenerPermission(this)
        val exact = PermissionHelper.hasExactAlarmPermission(this)
        val cal = PermissionHelper.hasCalendarPermission(this)

        updateButtonState(binding.btnPermLocation, loc, "허용하기")
        updateButtonState(binding.btnPermNotification, noti, "허용하기")
        updateButtonState(binding.btnPermListener, listener, "설정 열기")
        updateButtonState(binding.btnPermExactAlarm, exact, "설정 열기")
        updateButtonState(binding.btnPermCalendar, cal, "허용하기")

        val grantedCount = listOf(loc, noti, listener, exact, cal).count { it }
        binding.tvPermProgress.text = "필수 권한 $grantedCount / 5 허용됨"
        binding.tvPermProgress.setTextColor(
            ContextCompat.getColor(
                this,
                if (grantedCount == 5) R.color.accent_green else R.color.accent_red
            )
        )
        binding.btnStartApp.isEnabled = (grantedCount == 5)
    }

    private fun updateButtonState(btn: com.google.android.material.button.MaterialButton, granted: Boolean, defaultText: String) {
        if (granted) {
            btn.text = "허용됨 ✓"
            btn.isEnabled = false
        } else {
            btn.text = defaultText
            btn.isEnabled = true
        }
    }

    private fun proceedNext() {
        val repo = PlanRepository(this)
        val nextActivity = if (repo.isOnboardingCompleted()) {
            MainActivity::class.java
        } else {
            OnboardingActivity::class.java
        }
        startActivity(Intent(this, nextActivity))
        finish()
    }
}
