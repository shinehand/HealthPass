package com.healthpass.app.ui

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.health.connect.client.PermissionController
import com.healthpass.app.databinding.ActivityMainBinding
import java.time.LocalDate

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private var selectedDate: LocalDate = LocalDate.now()

    private val permissionLauncher =
        registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            if (granted.containsAll(viewModel.getPermissions())) {
                viewModel.checkAndLoadHealth(selectedDate)
            } else {
                Toast.makeText(this, "건강 데이터 접근 권한이 필요합니다.", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.hide()

        applyWindowInsets()
        observeViewModel()
        setupButtons()
        viewModel.checkAndLoadHealth(selectedDate)
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkAndLoadHealth(selectedDate)
    }

    private fun applyWindowInsets() {
        val baseLeft = binding.root.paddingLeft
        val baseTop = binding.root.paddingTop
        val baseRight = binding.root.paddingRight
        val baseBottom = binding.root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val topInset = maxOf(bars.top, cutout.top)
            view.updatePadding(
                left = baseLeft + bars.left,
                top = baseTop + topInset,
                right = baseRight + bars.right,
                bottom = baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun observeViewModel() {
        viewModel.uiState.observe(this) { state ->
            when (state) {
                is UiState.Idle -> showIdle()
                is UiState.Loading -> showLoading()
                is UiState.Success -> showData(state.snapshot)
                is UiState.Error -> showError(state.message)
                is UiState.PermissionRequired -> requestPermissions()
                is UiState.HealthConnectNotInstalled -> showInstallPrompt()
            }
        }
    }

    private fun setupButtons() {
        // 날짜 선택
        binding.btnPickDate.setOnClickListener {
            DatePickerDialog(
                this,
                { _, y, m, d ->
                    selectedDate = LocalDate.of(y, m + 1, d)
                    binding.btnPickDate.text = selectedDate.toString()
                    viewModel.checkAndLoadHealth(selectedDate)
                },
                selectedDate.year,
                selectedDate.monthValue - 1,
                selectedDate.dayOfMonth
            ).show()
        }

        binding.btnRefresh.setOnClickListener {
            viewModel.checkAndLoadHealth(selectedDate)
        }

        binding.btnSend.setOnClickListener {
            val snapshot = viewModel.snapshot.value ?: return@setOnClickListener
            startActivity(Intent(this, SendActivity::class.java).apply {
                putExtra(SendActivity.EXTRA_SNAPSHOT, snapshot)
                putExtra(SendActivity.EXTRA_HEALTH_TEXT, snapshot.toFormattedText())
            })
        }

        binding.btnRecipients.setOnClickListener {
            startActivity(Intent(this, RecipientsActivity::class.java))
        }
    }

    private fun showIdle() {
        binding.progressBar.visibility = View.GONE
        binding.layoutData.visibility = View.GONE
        binding.btnSend.isEnabled = false
    }

    private fun showLoading() {
        binding.progressBar.visibility = View.VISIBLE
        binding.layoutData.visibility = View.GONE
        binding.btnSend.isEnabled = false
    }

    private fun showData(snapshot: com.healthpass.app.model.HealthSnapshot) {
        binding.progressBar.visibility = View.GONE
        binding.layoutData.visibility = View.VISIBLE
        binding.btnSend.isEnabled = true

        binding.tvDate.text = "측정일: ${snapshot.date}"
        binding.tvSteps.text = snapshot.steps?.let { "%,d 걸음".format(it) } ?: "-"
        binding.tvHeartRate.text = snapshot.heartRateAvg?.let {
            "${it.toInt()} bpm (${snapshot.heartRateMin?.toInt()}-${snapshot.heartRateMax?.toInt()})"
        } ?: "-"
        binding.tvSleep.text = snapshot.sleepHours?.let { "${"%.1f".format(it)}시간" } ?: "-"
        binding.tvWeight.text = snapshot.weightKg?.let { "${"%.1f".format(it)} kg" } ?: "-"
        binding.tvBloodPressure.text =
            if (snapshot.systolicBP != null && snapshot.diastolicBP != null)
                "${snapshot.systolicBP.toInt()}/${snapshot.diastolicBP.toInt()} mmHg"
            else "-"
        binding.tvGlucose.text = snapshot.bloodGlucose?.let { "${"%.1f".format(it)} mg/dL" } ?: "-"
        binding.tvSpO2.text = snapshot.oxygenSaturation?.let { "${"%.1f".format(it)}%" } ?: "-"
        binding.tvDistance.text = snapshot.distanceKm?.let { "${"%.2f".format(it)} km" } ?: "-"
        binding.tvCalories.text = snapshot.activeCalories?.let { "${"%.0f".format(it)} kcal" } ?: "-"
    }

    private fun showError(message: String) {
        binding.progressBar.visibility = View.GONE
        binding.layoutData.visibility = View.GONE
        binding.btnSend.isEnabled = false
        Toast.makeText(this, "오류: $message", Toast.LENGTH_LONG).show()
    }

    private fun requestPermissions() {
        permissionLauncher.launch(viewModel.getPermissions())
    }

    private fun showInstallPrompt() {
        Toast.makeText(this, "Health Connect 앱이 필요합니다.", Toast.LENGTH_LONG).show()
        startActivity(Intent(Intent.ACTION_VIEW).apply {
            data = android.net.Uri.parse(
                "https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"
            )
        })
    }
}
