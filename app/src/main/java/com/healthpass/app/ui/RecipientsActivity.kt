package com.healthpass.app.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.provider.Settings
import android.provider.ContactsContract
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.healthpass.app.R
import com.healthpass.app.data.HealthConnectManager
import com.healthpass.app.data.RecipientStore
import com.healthpass.app.model.ContactType
import com.healthpass.app.model.Recipient
import com.healthpass.app.model.SendMethod
import com.healthpass.app.util.AlarmPermissionHelper
import com.healthpass.app.util.AutoSendScheduler
import kotlinx.coroutines.launch

class RecipientsActivity : AppCompatActivity() {

    private val healthManager by lazy { HealthConnectManager(this) }
    private lateinit var store: RecipientStore
    private lateinit var adapter: RecipientAdapter
    private var pendingContactField: com.google.android.material.textfield.TextInputEditText? = null
    private var pendingNameField: com.google.android.material.textfield.TextInputEditText? = null
    private var pendingContactInfoView: TextView? = null
    private val smsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                toast("문자 자동 전송은 SMS 권한이 있어야 동작합니다.")
            }
        }
    private val contactPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                launchContactPicker()
            } else {
                clearPendingContactTargets()
                toast("연락처에서 번호를 불러오려면 연락처 권한이 필요합니다.")
            }
        }
    private val contactPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val contactUri = result.data?.data
            if (result.resultCode != RESULT_OK || contactUri == null) {
                clearPendingContactTargets()
                return@registerForActivityResult
            }

            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            )
            contentResolver.query(contactUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val number = cursor.getString(0).orEmpty()
                    val displayName = cursor.getString(1).orEmpty()
                    pendingContactField?.setText(number)
                    if (pendingNameField?.text.isNullOrBlank() && displayName.isNotBlank()) {
                        pendingNameField?.setText(displayName)
                    }
                    pendingContactInfoView?.apply {
                        text = if (displayName.isNotBlank()) {
                            "선택된 연락처: $displayName · $number"
                        } else {
                            "선택된 번호: $number"
                        }
                        visibility = View.VISIBLE
                    }
                }
            }
            clearPendingContactTargets()
        }
    private val autoSendHealthPermissionLauncher =
        registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            val required = healthManager.getAutoSendPermissions()
            if (!granted.containsAll(required)) {
                toast("예약 전송을 쓰려면 Health Connect 백그라운드 권한이 필요합니다.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_recipients)
        supportActionBar?.title = "수신자 목록"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val guideContainer = findViewById<View>(R.id.guideContainer)
        val rv = findViewById<RecyclerView>(R.id.rvRecipients)
        val fab = findViewById<FloatingActionButton>(R.id.fabAdd)
        val guideTop = guideContainer.paddingTop
        val rvBottom = rv.paddingBottom
        val fabBottomMargin = (fab.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        val fabEndMargin = (fab.layoutParams as ViewGroup.MarginLayoutParams).marginEnd
        val actionBarHeight = resolveActionBarHeight()

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootRecipients)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val topInset = maxOf(bars.top, cutout.top)
            val bottomInset = maxOf(bars.bottom, cutout.bottom)
            guideContainer.updatePadding(top = guideTop + topInset + actionBarHeight)
            rv.updatePadding(bottom = rvBottom + bottomInset)
            fab.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = fabBottomMargin + bottomInset
                marginEnd = fabEndMargin + maxOf(bars.right, cutout.right)
            }
            insets
        }

        store = RecipientStore(this)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = RecipientAdapter(
            onDelete = { r ->
                AlertDialog.Builder(this)
                    .setTitle("수신자 삭제")
                    .setMessage("'${r.name}'을(를) 삭제할까요?")
                    .setPositiveButton("삭제") { _, _ ->
                        AutoSendScheduler.cancelForRecipient(this, r.id, r.autoSendTimes)
                        store.delete(r.id)
                        refresh()
                    }
                    .setNegativeButton("취소", null)
                    .show()
            },
            onEdit = { r -> showEditDialog(r) },
            onToggleAuto = { r ->
                val updated = r.copy(autoSendEnabled = !r.autoSendEnabled)
                store.save(updated)
                if (updated.autoSendEnabled) {
                    maybeRequestSmsPermission(updated)
                    maybeRequestAutoSendHealthPermission(updated)
                    maybeRequestExactAlarmPermission(updated)
                    if (AlarmPermissionHelper.canScheduleExactAlarms(this)) {
                        AutoSendScheduler.scheduleAll(
                            this,
                            updated.id,
                            updated.autoSendTimes,
                            r.autoSendTimes
                        )
                        toast("예약 전송 켜짐: ${formatTimes(updated.autoSendTimes)}")
                    } else {
                        toast("정시 자동 전송을 쓰려면 알람 및 리마인더 권한이 필요합니다.")
                    }
                } else {
                    AutoSendScheduler.cancelForRecipient(this, updated.id, updated.autoSendTimes)
                }
                refresh()
            },
            onEditHours = { r -> showEditHoursDialog(r) }
        )
        rv.adapter = adapter
        refresh()

        fab.setOnClickListener {
            showEditDialog(null)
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

    private fun refresh() = adapter.submitList(store.getAll())

    // ── 수신자 추가 / 편집 다이얼로그 ──────────────────────────────────
    private fun showEditDialog(existing: Recipient?) {
        val view = layoutInflater.inflate(R.layout.dialog_add_recipient, null)
        val etName = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etName)
        val tilContact = view.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.tilContact)
        val etContact = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etContact)
        val rgType = view.findViewById<RadioGroup>(R.id.rgType)
        val chipMethods = view.findViewById<ChipGroup>(R.id.chipGroupMethods)
        val btnPickContact = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnPickContact)
        val btnAddMethod = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnAddMethod)
        val tvSelectedContactInfo = view.findViewById<TextView>(R.id.tvSelectedContactInfo)
        val switchAuto = view.findViewById<SwitchCompat>(R.id.switchAuto)
        val layoutAutoTimes = view.findViewById<View>(R.id.layoutAutoTimes)
        val chipGroupTimes = view.findViewById<ChipGroup>(R.id.chipGroupTimes)
        val etNewHour = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etNewHour)
        val etNewMinute = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etNewMinute)
        val btnAddHour = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnAddHour)

        // 기존 데이터 채우기
        val methods = existing?.sendMethods?.toMutableList() ?: mutableListOf()
        val times = existing?.autoSendTimes?.toMutableList() ?: mutableListOf(DEFAULT_AUTO_SEND_TIME)
        existing?.let {
            etName.setText(it.name)
            switchAuto.isChecked = it.autoSendEnabled
            if (it.autoSendEnabled) layoutAutoTimes.visibility = View.VISIBLE
        }
        methods.forEach { addMethodChip(chipMethods, it, methods) }
        times.forEach { addTimeChip(chipGroupTimes, it, times) }

        // 자동전송 토글
        switchAuto.setOnCheckedChangeListener { _, checked ->
            layoutAutoTimes.visibility = if (checked) View.VISIBLE else View.GONE
        }

        // 타입 변경 → 힌트 변경
        rgType.setOnCheckedChangeListener { _, id ->
            tilContact.hint = "전화번호 (예: 010-1234-5678)"
            etContact.inputType = android.text.InputType.TYPE_CLASS_PHONE
            updateContactPickerState(btnPickContact, true)
        }
        updateContactPickerState(btnPickContact, true)

        btnPickContact.setOnClickListener {
            pendingContactField = etContact
            pendingNameField = etName
            pendingContactInfoView = tvSelectedContactInfo
            openContactPicker()
        }

        // 전송 수단 추가
        btnAddMethod.setOnClickListener {
            val type = ContactType.SMS
            val contact = etContact.text.toString().trim()
            if (contact.isEmpty()) {
                toast("연락처를 입력하세요."); return@setOnClickListener
            }
            val method = SendMethod(type, contact)
            if (methods.any { it.type == type && it.contact == contact }) {
                toast("이미 등록된 수단입니다."); return@setOnClickListener
            }
            addMethodChip(chipMethods, method, methods)
            etContact.text?.clear()
        }

        // 시각 추가
        btnAddHour.setOnClickListener {
            val time = buildTimeOrNull(etNewHour.text?.toString(), etNewMinute.text?.toString())
                ?: return@setOnClickListener
            when {
                times.contains(time) -> toast("이미 등록된 시각입니다.")
                else -> {
                    addTimeChip(chipGroupTimes, time, times)
                    etNewHour.text?.clear()
                    etNewMinute.text?.clear()
                }
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "수신자 추가" else "수신자 편집")
            .setView(view)
            .setPositiveButton("저장") { _, _ ->
                val name = etName.text.toString().trim()
                if (name.isEmpty()) { toast("이름을 입력하세요."); return@setPositiveButton }
                if (methods.isEmpty()) { toast("전송 수단을 하나 이상 추가하세요."); return@setPositiveButton }
                val r = Recipient(
                    id = existing?.id ?: System.currentTimeMillis(),
                    name = name,
                    sendMethods = methods.toList(),
                    autoSendEnabled = switchAuto.isChecked,
                    autoSendTimes = times.sortedBy(::timeSortKey).ifEmpty { listOf(DEFAULT_AUTO_SEND_TIME) }
                )
                store.save(r)
                maybeRequestSmsPermission(r)
                maybeRequestAutoSendHealthPermission(r)
                maybeRequestExactAlarmPermission(r)
                if (r.autoSendEnabled && AlarmPermissionHelper.canScheduleExactAlarms(this)) {
                    AutoSendScheduler.scheduleAll(
                        this,
                        r.id,
                        r.autoSendTimes,
                        existing?.autoSendTimes.orEmpty()
                    )
                } else if (!r.autoSendEnabled) {
                    AutoSendScheduler.cancelForRecipient(
                        this,
                        r.id,
                        existing?.autoSendTimes ?: r.autoSendTimes
                    )
                }
                refresh()
            }
            .setNegativeButton("취소", null)
            .show()
        dialog.setOnDismissListener { clearPendingContactTargets() }
    }

    // ── 시각만 편집 ───────────────────────────────────────────────────
    private fun showEditHoursDialog(r: Recipient) {
        val view = layoutInflater.inflate(R.layout.dialog_edit_hours, null)
        val chipGroup = view.findViewById<ChipGroup>(R.id.chipGroupEditHours)
        val etNewHour = view.findViewById<EditText>(R.id.etNewHourEdit)
        val etNewMinute = view.findViewById<EditText>(R.id.etNewMinuteEdit)
        val btnAdd = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnAddHourEdit)
        val times = r.autoSendTimes.toMutableList()
        times.forEach { addTimeChip(chipGroup, it, times) }
        btnAdd.setOnClickListener {
            val time = buildTimeOrNull(etNewHour.text?.toString(), etNewMinute.text?.toString())
                ?: return@setOnClickListener
            when {
                times.contains(time) -> toast("이미 등록된 시각입니다.")
                else -> {
                    addTimeChip(chipGroup, time, times)
                    etNewHour.text?.clear()
                    etNewMinute.text?.clear()
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle("알림 시각 편집")
            .setView(view)
            .setPositiveButton("저장") { _, _ ->
                val updated = r.copy(
                    autoSendTimes = times.sortedBy(::timeSortKey).ifEmpty { listOf(DEFAULT_AUTO_SEND_TIME) }
                )
                store.save(updated)
                maybeRequestSmsPermission(updated)
                maybeRequestAutoSendHealthPermission(updated)
                maybeRequestExactAlarmPermission(updated)
                if (updated.autoSendEnabled && AlarmPermissionHelper.canScheduleExactAlarms(this)) {
                    AutoSendScheduler.scheduleAll(
                        this,
                        updated.id,
                        updated.autoSendTimes,
                        r.autoSendTimes
                    )
                }
                refresh()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun addMethodChip(group: ChipGroup, method: SendMethod, list: MutableList<SendMethod>) {
        list.add(method)
        val chip = Chip(this).apply {
            text = "${method.type.icon()} ${method.type.label()}  ${method.contact}"
            isCloseIconVisible = true
            chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#E8F0FE"))
            setTextColor(Color.parseColor("#1A4FB3"))
            setOnCloseIconClickListener { list.remove(method); group.removeView(this) }
        }
        group.addView(chip)
    }

    private fun addTimeChip(group: ChipGroup, time: String, list: MutableList<String>) {
        if (!list.contains(time)) list.add(time)
        val chip = Chip(this).apply {
            text = formatTime(time)
            isCloseIconVisible = true
            setOnCloseIconClickListener { list.remove(time); group.removeView(this) }
        }
        group.addView(chip)
    }

    private fun buildTimeOrNull(hourText: String?, minuteText: String?): String? {
        val hour = hourText?.trim()?.toIntOrNull()
        val minute = minuteText?.trim()?.toIntOrNull()
        return when {
            hour == null || hour !in 0..23 -> {
                toast("시는 0~23 사이로 입력하세요.")
                null
            }
            minute == null || minute !in 0..59 -> {
                toast("분은 0~59 사이로 입력하세요.")
                null
            }
            else -> String.format("%02d:%02d", hour, minute)
        }
    }

    private fun formatTime(time: String): String {
        val parts = time.split(":")
        if (parts.size != 2) return time
        val hour = parts[0].toIntOrNull() ?: return time
        val minute = parts[1].toIntOrNull() ?: return time
        val ampm = if (hour < 12) "오전" else "오후"
        val displayHour = if (hour % 12 == 0) 12 else hour % 12
        return "$ampm ${displayHour}시 ${String.format("%02d", minute)}분"
    }

    private fun timeSortKey(time: String): Int {
        val parts = time.split(":")
        if (parts.size != 2) return Int.MAX_VALUE
        val hour = parts[0].toIntOrNull() ?: return Int.MAX_VALUE
        val minute = parts[1].toIntOrNull() ?: return Int.MAX_VALUE
        return hour * 60 + minute
    }

    private fun formatTimes(times: List<String>) =
        times.sortedBy(::timeSortKey).joinToString(", ") { formatTime(it) }

    private fun maybeRequestSmsPermission(recipient: Recipient) {
        if (!recipient.autoSendEnabled) return
        if (recipient.sendMethods.none { it.type == ContactType.SMS }) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED) return
        smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
    }

    private fun maybeRequestAutoSendHealthPermission(recipient: Recipient) {
        if (!recipient.autoSendEnabled || !healthManager.isAvailable()) return
        lifecycleScope.launch {
            if (!healthManager.hasAutoSendPermissions()) {
                autoSendHealthPermissionLauncher.launch(healthManager.getAutoSendPermissions())
            }
        }
    }

    private fun maybeRequestExactAlarmPermission(recipient: Recipient) {
        if (!recipient.autoSendEnabled) return
        if (AlarmPermissionHelper.canScheduleExactAlarms(this)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        toast("정시 자동 전송을 위해 알람 및 리마인더 권한이 필요합니다.")
        startActivity(AlarmPermissionHelper.buildSettingsIntent(this))
    }

    private fun openContactPicker() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED) {
            contactPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            return
        }
        launchContactPicker()
    }

    private fun launchContactPicker() {
        contactPickerLauncher.launch(
            Intent(
                Intent.ACTION_PICK,
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            )
        )
    }

    private fun clearPendingContactTargets() {
        pendingContactField = null
        pendingNameField = null
        pendingContactInfoView = null
    }

    private fun updateContactPickerState(
        button: com.google.android.material.button.MaterialButton,
        enabled: Boolean
    ) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.5f
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    companion object {
        private const val DEFAULT_AUTO_SEND_TIME = "08:00"
    }
}

// ── Adapter ──────────────────────────────────────────────────────────────────
class RecipientAdapter(
    private val onDelete: (Recipient) -> Unit,
    private val onEdit: (Recipient) -> Unit,
    private val onToggleAuto: (Recipient) -> Unit,
    private val onEditHours: (Recipient) -> Unit
) : RecyclerView.Adapter<RecipientAdapter.VH>() {

    private val items = mutableListOf<Recipient>()

    fun submitList(list: List<Recipient>) {
        items.clear(); items.addAll(list); notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_recipient, parent, false))

    override fun getItemCount() = items.size
    override fun onBindViewHolder(h: VH, pos: Int) = h.bind(items[pos])

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
        private val tvName: TextView = v.findViewById(R.id.tvName)
        private val tvPrimaryContact: TextView = v.findViewById(R.id.tvPrimaryContact)
        private val chipMethods: ChipGroup = v.findViewById(R.id.chipGroupMethods)
        private val chipHours: ChipGroup = v.findViewById(R.id.chipGroupHours)
        private val tvAutoOff: TextView = v.findViewById(R.id.tvAutoOff)
        private val switchAuto: SwitchCompat = v.findViewById(R.id.switchAutoItem)
        private val btnEdit: View = v.findViewById(R.id.btnEdit)
        private val btnDelete: View = v.findViewById(R.id.btnDelete)

        fun bind(r: Recipient) {
            tvName.text = r.name
            tvPrimaryContact.text = r.sendMethods.firstOrNull()?.contact ?: "전화번호 없음"
            btnEdit.setOnClickListener { onEdit(r) }
            btnDelete.setOnClickListener { onDelete(r) }

            // 전송 수단 칩
            chipMethods.removeAllViews()
            r.sendMethods.forEach { m ->
                val chip = Chip(itemView.context).apply {
                    text = "${m.type.icon()} ${m.contact}"
                    isClickable = false
                    chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#F2F4F7"))
                    setTextColor(Color.parseColor("#374151"))
                }
                chipMethods.addView(chip)
            }

            // 자동 전송 토글
            switchAuto.setOnCheckedChangeListener(null)
            switchAuto.isChecked = r.autoSendEnabled
            switchAuto.setOnCheckedChangeListener { _, _ -> onToggleAuto(r) }

            // 자동 전송 시각 칩
            chipHours.removeAllViews()
            if (r.autoSendEnabled) {
                tvAutoOff.visibility = View.GONE
                chipHours.visibility = View.VISIBLE
                r.autoSendTimes.sortedBy(::timeSortKey).forEach { time ->
                    val chip = Chip(itemView.context).apply {
                        text = formatTimeLabel(time)
                        isClickable = false
                        chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#E8F0FE"))
                        setTextColor(Color.parseColor("#1A4FB3"))
                    }
                    chipHours.addView(chip)
                }
                val editChip = Chip(itemView.context).apply {
                    text = "✏️ 시각 편집"
                    chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#F2F4F7"))
                    setTextColor(Color.parseColor("#374151"))
                    setOnClickListener { onEditHours(r) }
                }
                chipHours.addView(editChip)
            } else {
                chipHours.visibility = View.GONE
                tvAutoOff.visibility = View.VISIBLE
            }
        }
    }

    private fun timeSortKey(time: String): Int {
        val parts = time.split(":")
        if (parts.size != 2) return Int.MAX_VALUE
        val hour = parts[0].toIntOrNull() ?: return Int.MAX_VALUE
        val minute = parts[1].toIntOrNull() ?: return Int.MAX_VALUE
        return hour * 60 + minute
    }

    private fun formatTimeLabel(time: String): String {
        val parts = time.split(":")
        if (parts.size != 2) return time
        val hour = parts[0].toIntOrNull() ?: return time
        val minute = parts[1].toIntOrNull() ?: return time
        val ap = if (hour < 12) "오전" else "오후"
        val displayHour = if (hour % 12 == 0) 12 else hour % 12
        return "$ap ${displayHour}시 ${String.format("%02d", minute)}분"
    }
}
