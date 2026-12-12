package com.legendsayantan.adbtools.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckedTextView
import androidx.recyclerview.widget.RecyclerView

/**
 * A list of apps with checkboxes. [selected] holds the chosen package names and
 * survives filtering, so ticks are kept when the visible list changes.
 */
class CheckableAppAdapter(
    private val allApps: List<Pair<String, String>>, // package to app name
    val selected: MutableSet<String>,
    private val onSelectionChanged: () -> Unit
) : RecyclerView.Adapter<CheckableAppAdapter.ViewHolder>() {

    private var visible: List<Pair<String, String>> = allApps

    fun filter(query: String) {
        val q = query.trim()
        visible = if (q.isEmpty()) allApps
        else allApps.filter { it.first.contains(q, true) || it.second.contains(q, true) }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(android.R.layout.simple_list_item_multiple_choice, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val (pkg, name) = visible[position]
        holder.text.text = name
        holder.text.isChecked = pkg in selected
        holder.text.setOnClickListener {
            if (!selected.remove(pkg)) selected.add(pkg)
            holder.text.isChecked = pkg in selected
            onSelectionChanged()
        }
    }

    override fun getItemCount() = visible.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text: CheckedTextView = itemView.findViewById(android.R.id.text1)
    }
}
