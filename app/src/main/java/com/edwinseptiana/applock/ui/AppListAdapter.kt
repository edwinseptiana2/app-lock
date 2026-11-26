package com.edwinseptiana.applock.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.edwinseptiana.applock.data.AppInfo
import com.edwinseptiana.applock.databinding.ItemAppBinding

/**
 * Adapter untuk menampilkan daftar aplikasi dengan toggle kunci.
 */
class AppListAdapter(
    private val onLockToggle: (AppInfo, Boolean) -> Unit
) : ListAdapter<AppInfo, AppListAdapter.AppViewHolder>(AppDiffCallback()) {

    inner class AppViewHolder(
        private val binding: ItemAppBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(appInfo: AppInfo) {
            binding.imgAppIcon.setImageDrawable(appInfo.icon)
            binding.tvAppName.text = appInfo.appName
            binding.tvPackageName.text = appInfo.packageName

            // Hindari trigger listener saat set programmatically
            binding.switchLock.setOnCheckedChangeListener(null)
            binding.switchLock.isChecked = appInfo.isLocked
            binding.switchLock.setOnCheckedChangeListener { _, isChecked ->
                appInfo.isLocked = isChecked
                onLockToggle(appInfo, isChecked)
            }

            binding.root.setOnClickListener {
                binding.switchLock.isChecked = !binding.switchLock.isChecked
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
            return oldItem == newItem
        }
    }
}
