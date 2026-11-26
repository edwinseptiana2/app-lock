package com.edwinseptiana.applock.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.edwinseptiana.applock.data.AppInfo
import com.edwinseptiana.applock.databinding.ItemAppBinding

/**
 * Adapter untuk menampilkan daftar aplikasi dengan toggle kunci dan badge batas waktu (timeout).
 */
class AppListAdapter(
    private val onLockToggle: (AppInfo, Boolean) -> Unit,
    private val onTimeoutClick: (AppInfo) -> Unit
) : ListAdapter<AppInfo, AppListAdapter.AppViewHolder>(AppDiffCallback()) {

    inner class AppViewHolder(
        private val binding: ItemAppBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(appInfo: AppInfo) {
            binding.imgAppIcon.setImageDrawable(appInfo.icon)
            binding.tvAppName.text = appInfo.appName
            binding.tvPackageName.text = appInfo.packageName

            updateTimeoutBadge(appInfo)

            binding.tvTimeoutBadge.setOnClickListener {
                if (appInfo.isLocked) {
                    onTimeoutClick(appInfo)
                }
            }

            // Hindari trigger listener saat set programmatically
            binding.switchLock.setOnCheckedChangeListener(null)
            binding.switchLock.isChecked = appInfo.isLocked
            binding.switchLock.setOnCheckedChangeListener { _, isChecked ->
                appInfo.isLocked = isChecked
                updateTimeoutBadge(appInfo)
                onLockToggle(appInfo, isChecked)
            }

            binding.root.setOnClickListener {
                binding.switchLock.isChecked = !binding.switchLock.isChecked
            }
        }

        private fun updateTimeoutBadge(appInfo: AppInfo) {
            if (appInfo.isLocked) {
                binding.tvTimeoutBadge.visibility = View.VISIBLE
                binding.tvTimeoutBadge.text = if (appInfo.timeoutMinutes <= 0) {
                    "⏱️ Kunci saat keluar (Ubah)"
                } else {
                    "⏱️ Kunci tiap ${appInfo.timeoutMinutes} menit (Ubah)"
                }
            } else {
                binding.tvTimeoutBadge.visibility = View.GONE
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val binding = ItemAppBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return AppViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    private class AppDiffCallback : DiffUtil.ItemCallback<AppInfo>() {
        override fun areItemsTheSame(oldItem: AppInfo, newItem: AppInfo): Boolean {
            return oldItem.packageName == newItem.packageName
        }

        override fun areContentsTheSame(oldItem: AppInfo, newItem: AppInfo): Boolean {
            return oldItem.packageName == newItem.packageName &&
                    oldItem.isLocked == newItem.isLocked &&
                    oldItem.timeoutMinutes == newItem.timeoutMinutes
        }
    }
}
