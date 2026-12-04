package com.autoplan.ai.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.autoplan.ai.data.PlanItem
import com.autoplan.ai.databinding.ItemAlarmBinding

class AlarmAdapter(
    private var items: List<PlanItem>,
    private val onToggleAlarm: (PlanItem, Boolean) -> Unit
) : RecyclerView.Adapter<AlarmAdapter.AlarmViewHolder>() {

    inner class AlarmViewHolder(val binding: ItemAlarmBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AlarmViewHolder {
        val binding = ItemAlarmBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return AlarmViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AlarmViewHolder, position: Int) {
        val item = items[position]
        with(holder.binding) {
            tvAlarmDate.text = item.formattedAlarmDate()
            tvAlarmMainTime.text = "기상 ${item.formattedAlarmTime()} · 출발 ${item.formattedDepartureTime()}"
            tvAlarmPlanTitle.text = "${item.title} (${item.formattedAppointmentTime()} · ${item.location})"
            tvAlarmBreakdown.text =
                "준비 ${item.prepMinutes}분 + 이동 ${item.transitMinutes}분 + 여유 ${item.safeBufferMinutes}분 역산"

            val alpha = if (item.alarmEnabled) 1.0f else 0.45f
            tvAlarmMainTime.alpha = alpha
            tvAlarmPlanTitle.alpha = alpha

            switchAlarmEnabled.setOnCheckedChangeListener(null)
            switchAlarmEnabled.isChecked = item.alarmEnabled
            switchAlarmEnabled.setOnCheckedChangeListener { _, isChecked ->
                onToggleAlarm(item, isChecked)
            }
        }
    }

    override fun getItemCount(): Int = items.size

    fun submitList(newItems: List<PlanItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
