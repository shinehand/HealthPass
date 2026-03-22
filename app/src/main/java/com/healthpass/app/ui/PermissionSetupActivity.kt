package com.healthpass.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.healthpass.app.R
import com.healthpass.app.data.HealthConnectManager
import com.healthpass.app.util.AlarmPermissionHelper
import kotlinx.coroutines.launch

class PermissionSetupActivity : AppCompatActivity() {

    private lateinit var healthManager: HealthConnectManager
    private lateinit var tvHealthConnectStatus: TextView
    private lateinit var tvBackgroundHealthStatus: TextView
    private lateinit var tvExactAlarmStatus: TextView
    private lateinit var tvSmsStatus: TextView
    private lateinit var tvNotificationStatus: TextView
    private lateinit var tvContactsStatus: TextView
    private lateinit var tvHelperText: TextView
    private lateinit var btnPrimaryAction: MaterialButton
    private lateinit var btnOpenHealthConnect: MaterialButton

    private var flowInProgress = false

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshState(continueFlow = flowInProgress)
        }

    private val smsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                flowInProgress = false
                toast("문자 자동 전송을 쓰려면 SMS 권한이 필요합니다.")
            }
            refreshState(continueFlow = granted && flowInProgress)
        }

    private val contactsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshState(continueFlow = flowInProgress)
        }

    private val healthPermissionLauncher =
        registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            val required = healthManager.getAutoSendPermissions()
            val grantedAll = granted.containsAll(required)
            if (!grantedAll) {
                flowInProgress = false
                toast("건강 데이터와 백그라운드 읽기 권한이 필요합니다.")
            }
            refreshState(continueFlow = grantedAll && flowInProgress)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_permission_setup)

        healthManager = HealthConnectManager(this)
        supportActionBar?.hide()

        tvHealthConnectStatus = findViewById(R.id.tvHealthConnectStatus)
        tvBackgroundHealthStatus = findViewById(R.id.tvBackgroundHealthStatus)
        tvExactAlarmStatus = findViewById(R.id.tvExactAlarmStatus)
        tvSmsStatus = findViewById(R.id.tvSmsStatus)
        tvNotificationStatus = findViewById(R.id.tvNotificationStatus)
        tvContactsStatus = findViewById(R.id.tvContactsStatus)
        tvHelperText = findViewById(R.id.tvPermissionHelper)
        btnPrimaryAction = findViewById(R.id.btnPrimaryAction)
        btnOpenHealthConnect = findViewById(R.id.btnOpenHealthConnect)

        applyWindowInsets()

        btnPrimaryAction.setOnClickListener {
            refreshState(startFlow = true)
        }
        btnOpenHealthConnect.setOnClickListener {
            openHealthConnectStore()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshState(continueFlow = flowInProgress)
    }

    private fun applyWindowInsets() {
        val root = findViewById<android.view.View>(R.id.rootPermissionSetup)
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val topInset = maxOf(bars.top, cutout.top)
            view.updatePadding(
                left = baseLeft + bars.left,
                top = baseTop + topInset,
                right = baseRight + bars.right,
                bottom = baseBottom + maxOf(bars.bottom, cutout.bottom)
            )
            insets
        }
    }

    private fun refreshState(startFlow: Boolean = false, continueFlow: Boolean = false) {
        lifecycleScope.launch {
            val state = loadPermissionState()
            render(state)

            if (shouldOpenMain(state)) {
                openMain()
                return@launch
            }

            if (startFlow) {
                flowInProgress = true
                runPermissionFlow(state)
            } else if (continueFlow && flowInProgress) {
                runPermissionFlow(state)
            }
        }
    }

    private suspend fun loadPermissionState(): PermissionState {
        val healthAvailable = healthManager.isAvailable()
        val foregroundGranted = healthAvailable && healthManager.hasForegroundPermissions()
        val backgroundGranted = when {
            !healthAvailable -> false
            !healthManager.supportsBackgroundRead() -> true
            else -> healthManager.hasBackgroundReadPermission()
        }

        return PermissionState(
            healthAvailable = healthAvailable,
            healthForegroundGranted = foregroundGranted,
            healthBackgroundGranted = backgroundGranted,
            exactAlarmGranted = AlarmPermissionHelper.canScheduleExactAlarms(this),
            smsGranted = hasPermission(Manifest.permission.SEND_SMS),
            notificationGranted = hasNotificationPermission(),
            contactsGranted = hasPermission(Manifest.permission.READ_CONTACTS)
        )
    }

    private fun render(state: PermissionState) {
        bindStatus(
            tvHealthConnectStatus,
            if (state.healthForegroundGranted) "허용됨" else if (state.healthAvailable) "필요" else "설치 필요",
            positive = state.healthForegroundGranted
        )
        bindStatus(
            tvBackgroundHealthStatus,
            when {
                !state.healthAvailable -> "설치 필요"
                state.healthBackgroundGranted -> "허용됨"
                else -> "필요"
            },
            positive = state.healthBackgroundGranted
        )
        bindStatus(
            tvExactAlarmStatus,
            if (state.exactAlarmGranted) "허용됨" else "필요",
            state.exactAlarmGranted
        )
        bindStatus(tvSmsStatus, if (state.smsGranted) "허용됨" else "필요", state.smsGranted)
        bindStatus(
            tvNotificationStatus,
            if (state.notificationGranted) "허용됨" else "선택",
            state.notificationGranted
        )
        bindStatus(
            tvContactsStatus,
            if (state.contactsGranted) "허용됨" else "선택",
            state.contactsGranted
        )

        btnOpenHealthConnect.visibility = if (state.healthAvailable) android.view.View.GONE else android.view.View.VISIBLE

        val coreReady = state.coreReady
        btnPrimaryAction.text = when {
            !state.healthAvailable -> "Health Connect 설치"
            coreReady -> "앱 시작하기"
            else -> "권한 한 번에 설정"
        }

        tvHelperText.text = when {
            !state.healthAvailable ->
                "Health Connect 앱이 설치되어 있어야 건강 데이터 조회와 예약 전송이 동작합니다."
            coreReady ->
                "필수 권한은 준비됐습니다. 알림과 연락처 권한은 더 편하게 쓰기 위한 선택 권한입니다."
            else ->
                "처음 한 번 권한을 설정하면 예약 시각에 맞춰 백그라운드 자동 문자 전송과 건강 데이터 조회를 사용할 수 있습니다."
        }
    }

    private fun runPermissionFlow(state: PermissionState) {
        when {
            !state.healthAvailable -> {
                flowInProgress = false
                openHealthConnectStore()
            }
            !state.exactAlarmGranted -> {
                startActivity(AlarmPermissionHelper.buildSettingsIntent(this))
            }
            !state.notificationGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            !state.contactsGranted -> {
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            }
            !state.smsGranted -> {
                smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
            }
            !state.healthForegroundGranted || !state.healthBackgroundGranted -> {
                healthPermissionLauncher.launch(healthManager.getAutoSendPermissions())
            }
            else -> {
                flowInProgress = false
                openMain()
            }
        }
    }

    private fun bindStatus(view: TextView, text: String, positive: Boolean) {
        view.text = text
        val colorRes = if (positive) android.R.color.holo_green_dark else android.R.color.holo_red_dark
        view.setTextColor(ContextCompat.getColor(this, colorRes))
    }

    private fun shouldOpenMain(state: PermissionState): Boolean = state.coreReady

    private fun openMain() {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        )
        finish()
    }

    private fun openHealthConnectStore() {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata")
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            toast("Health Connect 설치 화면을 열지 못했습니다.")
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            hasPermission(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private data class PermissionState(
        val healthAvailable: Boolean,
        val healthForegroundGranted: Boolean,
        val healthBackgroundGranted: Boolean,
        val exactAlarmGranted: Boolean,
        val smsGranted: Boolean,
        val notificationGranted: Boolean,
        val contactsGranted: Boolean
    ) {
        val coreReady: Boolean
            get() = healthAvailable &&
                healthForegroundGranted &&
                healthBackgroundGranted &&
                exactAlarmGranted &&
                smsGranted
    }
}
