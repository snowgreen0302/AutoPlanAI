package com.autoplan.ai

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.autoplan.ai.ai.AppointmentClassifier
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.ActivityMainBinding
import com.autoplan.ai.ui.AiLabFragment
import com.autoplan.ai.ui.AlarmFragment
import com.autoplan.ai.ui.HomeFragment
import com.autoplan.ai.ui.SettingsFragment
import com.autoplan.ai.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: PlanRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repository = PlanRepository(this)
        if (!PermissionHelper.hasAllRequiredPermissions(this)) {
            startActivity(Intent(this, PermissionGateActivity::class.java))
            finish()
            return
        }
        if (!repository.isOnboardingCompleted()) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 백그라운드에서 AI 모델 1회 사전 로드 (UI 스레드 블로킹 및 중복 로드 방지)
        lifecycleScope.launch(Dispatchers.Default) {
            AppointmentClassifier.getInstance(applicationContext)
        }

        if (savedInstanceState == null) {
            switchFragment(HomeFragment())
        }

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> switchFragment(HomeFragment())
                R.id.nav_alarms -> switchFragment(AlarmFragment())
                R.id.nav_ai_lab -> switchFragment(AiLabFragment())
                R.id.nav_settings -> switchFragment(SettingsFragment.newInstance(false))
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        if (!PermissionHelper.hasAllRequiredPermissions(this)) {
            startActivity(Intent(this, PermissionGateActivity::class.java))
            finish()
            return
        }
        if (!repository.isOnboardingCompleted()) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        binding.tvListenerBadge.text = "● 감지 활성"
    }

    fun updateHeaderStatus() {
        // 개발자용 상태 문구는 숨김 처리됨
    }

    fun showMissingHomeAddressDialog() {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("기본 출발지 미설정")
            .setMessage("기본 출발지가 설정되지 않았습니다!\n에이전트 설정에서 집 주소를 입력해주세요.")
            .setCancelable(false)
            .setPositiveButton("집 주소 입력하러 가기") { _, _ ->
                binding.bottomNavigation.selectedItemId = R.id.nav_settings
                switchFragment(SettingsFragment.newInstance(focusHomeAddress = true))
            }
            .show()
    }

    private fun switchFragment(fragment: Fragment) {
        if (isFinishing || isDestroyed) return
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commitAllowingStateLoss()
    }
}
