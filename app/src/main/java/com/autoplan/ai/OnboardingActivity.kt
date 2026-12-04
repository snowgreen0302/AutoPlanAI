package com.autoplan.ai

import android.content.Intent
import android.os.Bundle
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.ActivityOnboardingBinding
import com.autoplan.ai.transit.TmapTransitService
import kotlinx.coroutines.launch

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var repository: PlanRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = PlanRepository(this)

        binding.etOnboardName.setText(repository.getUserName())
        binding.etOnboardHomeAddress.setText(repository.getHomeAddress())

        val initialPrep = repository.getPrepMinutes()
        setPrepMinutesUi(initialPrep)

        binding.seekOnboardPrep.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvOnboardPrepValue.text = "${progress + 10}분"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.btnPrep30.setOnClickListener { setPrepMinutesUi(30) }
        binding.btnPrep40.setOnClickListener { setPrepMinutesUi(40) }
        binding.btnPrep60.setOnClickListener { setPrepMinutesUi(60) }

        binding.btnCompleteOnboarding.setOnClickListener {
            val name = binding.etOnboardName.text.toString().trim()
            val address = binding.etOnboardHomeAddress.text.toString().trim()
            val prepMinutes = binding.seekOnboardPrep.progress + 10

            if (address.isBlank()) {
                binding.etOnboardHomeAddress.error = "기본 출발지(집 주소)를 입력해주세요."
                binding.etOnboardHomeAddress.requestFocus()
                Toast.makeText(this, "대중교통 계산을 위해 집 주소를 입력해주세요!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            binding.btnCompleteOnboarding.isEnabled = false
            binding.btnCompleteOnboarding.text = "출발지 위치 확인 중..."

            lifecycleScope.launch {
                val (lat, lon) = TmapTransitService.resolveCoordinates(
                    this@OnboardingActivity,
                    BuildConfig.TMAP_API_KEY,
                    address
                )
                repository.setUserName(name)
                repository.setHomeLocation(address, lat, lon)
                repository.setPrepMinutes(prepMinutes)
                repository.setOnboardingCompleted(true)

                val greetingName = if (name.isNotBlank()) "${name}님, " else ""
                Toast.makeText(
                    this@OnboardingActivity,
                    "${greetingName}초기 설정이 완료되었습니다!",
                    Toast.LENGTH_SHORT
                ).show()

                startActivity(Intent(this@OnboardingActivity, MainActivity::class.java))
                finish()
            }
        }
    }

    private fun setPrepMinutesUi(minutes: Int) {
        val clamped = minutes.coerceIn(10, 120)
        binding.seekOnboardPrep.progress = clamped - 10
        binding.tvOnboardPrepValue.text = "${clamped}분"
    }
}
