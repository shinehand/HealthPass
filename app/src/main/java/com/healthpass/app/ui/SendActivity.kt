package com.healthpass.app.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.chip.Chip
import com.healthpass.app.R
import com.healthpass.app.data.RecipientStore
import com.healthpass.app.databinding.ActivitySendBinding
import com.healthpass.app.model.HealthSnapshot
import com.healthpass.app.model.Recipient
import com.healthpass.app.util.PdfReportBuilder

class SendActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SNAPSHOT = "snapshot"
        const val EXTRA_HEALTH_TEXT = "health_text"
        const val EXTRA_SELECTED_RECIPIENT_ID = "selected_recipient_id"
    }

    private lateinit var binding: ActivitySendBinding
    private var snapshot: HealthSnapshot? = null
    private var healthText = ""
    private var selectedRecipient: Recipient? = null
    private var preferredRecipientId: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySendBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.title = "건강 데이터 전송"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        applyWindowInsets()

        snapshot = readSnapshotExtra()
        preferredRecipientId = intent.getLongExtra(EXTRA_SELECTED_RECIPIENT_ID, -1L)
        healthText = snapshot?.toFormattedText()
            ?: intent.getStringExtra(EXTRA_HEALTH_TEXT)
            ?: ""
        binding.tvPreview.text = healthText
        loadRecipientChips()
        setupButtons()
    }

    private fun applyWindowInsets() {
        val baseLeft = binding.root.paddingLeft
        val baseTop = binding.root.paddingTop
        val baseRight = binding.root.paddingRight
        val baseBottom = binding.root.paddingBottom
        val actionBarHeight = resolveActionBarHeight()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val topInset = maxOf(bars.top, cutout.top)
            view.updatePadding(
                left = baseLeft + bars.left,
                top = baseTop + topInset + actionBarHeight,
                right = baseRight + bars.right,
                bottom = baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun resolveActionBarHeight(): Int {
        val value = TypedValue()
        return if (theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, value, true)) {
            TypedValue.complexToDimensionPixelSize(value.data, resources.displayMetrics)
        } else {
            0
        }
    }

    private fun loadRecipientChips() {
        binding.chipGroupRecipients.removeAllViews()
        val store = RecipientStore(this)
        val recipients = store.getAll()

        if (recipients.isEmpty()) {
            binding.chipGroupRecipients.addView(Chip(this).apply {
                text = "저장된 수신자 없음"; isEnabled = false
            })
            return
        }

        recipients.forEach { r ->
            val methodSummary = r.sendMethods.joinToString("/") { it.type.icon() }
            val chip = Chip(this).apply {
                text = "$methodSummary ${r.name}"
                isCheckable = true
                chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#E5EEF9"))
                setTextColor(Color.parseColor("#1F2937"))
                checkedIconTint = ColorStateList.valueOf(Color.parseColor("#1A73E8"))
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        selectedRecipient = r
                        val first = r.sendMethods.firstOrNull()
                        binding.etRecipient.setText(first?.contact ?: "")
                    } else if (selectedRecipient?.id == r.id) {
                        selectedRecipient = null
                        binding.etRecipient.text?.clear()
                    }
                }
            }
            binding.chipGroupRecipients.addView(chip)
            if (r.id == preferredRecipientId) {
                chip.isChecked = true
            }
        }
    }

    private fun setupButtons() {
        binding.btnSendSms.setOnClickListener {
            val r = selectedRecipient
            if (r != null) {
                val smsMethods = r.sendMethods
                if (smsMethods.isEmpty()) { toast("이 수신자에게 문자 수단이 없습니다."); return@setOnClickListener }
                smsMethods.forEach { sendViaSms(it.contact) }
            } else {
                val phone = binding.etRecipient.text.toString().trim()
                if (phone.isEmpty()) { toast("전화번호를 입력해주세요."); return@setOnClickListener }
                sendViaSms(phone)
            }
        }

        // 선택된 수신자의 모든 수단으로 한번에 전송
        binding.btnSendAll.setOnClickListener {
            val r = selectedRecipient ?: run { toast("위에서 수신자를 선택하세요."); return@setOnClickListener }
            r.sendMethods.forEach { m -> sendViaSms(m.contact) }
            toast("${r.name}의 ${r.sendMethods.size}개 수단으로 전송했습니다.")
        }

        binding.btnShareOther.setOnClickListener { shareViaSystem() }
        binding.btnSendPdf.setOnClickListener { sharePdf() }
        binding.btnManageRecipients.setOnClickListener {
            startActivity(Intent(this, RecipientsActivity::class.java))
        }
    }

    private fun sendViaSms(phone: String) {
        startActivity(Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$phone")
            putExtra("sms_body", healthText)
        })
    }

    private fun shareViaSystem() {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, healthText)
        }, "공유 앱 선택"))
    }

    private fun sharePdf() {
        try {
            val currentSnapshot = snapshot
                ?: run {
                    toast("건강 데이터가 없어 PDF를 만들 수 없습니다.")
                    return
                }
            val file = PdfReportBuilder.build(this, currentSnapshot)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "[HealthPass] 건강 리포트")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "PDF 공유"))
        } catch (e: Exception) { toast("PDF 생성 실패: ${e.message}") }
    }

    private fun readSnapshotExtra(): HealthSnapshot? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra(EXTRA_SNAPSHOT, HealthSnapshot::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra(EXTRA_SNAPSHOT) as? HealthSnapshot
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onResume() {
        super.onResume()
        loadRecipientChips()
    }
    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}
