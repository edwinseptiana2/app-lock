package com.edwinseptiana.applock.ui

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.databinding.ActivityIntruderGalleryBinding
import com.edwinseptiana.applock.util.IntruderCaptureHelper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class IntruderGalleryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityIntruderGalleryBinding
    private var intruderList = mutableListOf<File>()
    private lateinit var adapter: IntruderAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityIntruderGalleryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarIntruder.setNavigationOnClickListener { finish() }

        adapter = IntruderAdapter()
        binding.recyclerViewIntruders.layoutManager = LinearLayoutManager(this)
        binding.recyclerViewIntruders.adapter = adapter

        loadIntruders()
    }

    private fun loadIntruders() {
        intruderList = IntruderCaptureHelper.getIntruderPhotos(this).toMutableList()
        if (intruderList.isEmpty()) {
            binding.tvEmptyIntruder.visibility = View.VISIBLE
            binding.recyclerViewIntruders.visibility = View.GONE
        } else {
            binding.tvEmptyIntruder.visibility = View.GONE
            binding.recyclerViewIntruders.visibility = View.VISIBLE
            adapter.notifyDataSetChanged()
        }
    }

    inner class IntruderAdapter : RecyclerView.Adapter<IntruderAdapter.ViewHolder>() {

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val img: ImageView = itemView.findViewById(R.id.imgIntruder)
            val tvApp: TextView = itemView.findViewById(R.id.tvIntruderApp)
            val tvDate: TextView = itemView.findViewById(R.id.tvIntruderDate)
            val btnDelete: View = itemView.findViewById(R.id.btnDeleteIntruder)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_intruder, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val file = intruderList[position]
            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            holder.img.setImageBitmap(bitmap)

            // Nama file format: INTRUDER_AppName_yyyyMMdd_HHmmss.jpg
            val nameParts = file.nameWithoutExtension.split("_")
            val appName = if (nameParts.size >= 2) nameParts[1] else "Aplikasi"
            holder.tvApp.text = "Mencoba membuka: $appName"

            val dateStr = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(file.lastModified()))
            holder.tvDate.text = dateStr

            holder.btnDelete.setOnClickListener {
                if (IntruderCaptureHelper.deleteIntruderPhoto(file)) {
                    intruderList.removeAt(position)
                    notifyItemRemoved(position)
                    notifyItemRangeChanged(position, intruderList.size)
                    if (intruderList.isEmpty()) {
                        binding.tvEmptyIntruder.visibility = View.VISIBLE
                    }
                    Toast.makeText(this@IntruderGalleryActivity, "Foto dihapus", Toast.LENGTH_SHORT).show()
                }
            }
        }

        override fun getItemCount(): Int = intruderList.size
    }
}
