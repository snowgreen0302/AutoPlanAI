package com.autoplan.ai.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.autoplan.ai.data.PlanItem
import com.autoplan.ai.databinding.ItemPlanBinding

class PlanAdapter(
    private var items: List<PlanItem>,
    private val onEdit: (PlanItem) -> Unit,
    private val onDelete: (PlanItem) -> Unit
) : RecyclerView.Adapter<PlanAdapter.PlanViewHolder>() {

    inner class PlanViewHolder(val binding: ItemPlanBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PlanViewHolder {
        val binding = ItemPlanBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PlanViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PlanViewHolder, position: Int) {
        val item = items[position]
        with(holder.binding) {
            tvItemDateBadge.text = item.formattedAppointmentTime()
            tvItemLocation.text = "${item.location} · ${item.safeSourceApp}"
            tvItemTitle.text = item.title
            tvItemRelation.text = item.relationDisplayName().substringBefore(" (")
            tvItemOriginalMsg.text = "원문: \"${item.safeOriginalMessage}\""
            tvItemTransitRoute.text = "경로: ${item.safeTransitRouteShort}"
            tvItemAlarmSummary.text =
                "기상 ${item.formattedAlarmTime()} · 출발 ${item.formattedDepartureTime()} (이동 ${item.transitMinutes}분)"
            tvItemConfidence.text = "AI ${(item.confidence * 100).toInt()}%"
            btnEditPlan.setOnClickListener { onEdit(item) }
            btnDeletePlan.setOnClickListener { onDelete(item) }
        }
    }

    override fun getItemCount(): Int = items.size

    fun submitList(newItems: List<PlanItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
