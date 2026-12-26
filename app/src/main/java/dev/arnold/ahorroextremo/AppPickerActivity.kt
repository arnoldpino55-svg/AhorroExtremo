package dev.arnold.ahorroextremo

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Xiaomi-style "Añadir" / Edit Apps screen:
 * - Top bar: "Añadir" + blue "Listo" button
 * - Top strip: 6 outlined slots with red "-" badges to remove in 1 tap
 * - Search bar: "Buscar aplicaciones"
 * - 4-column grid of all launchable installed apps with blue checkmark badges (max 6)
 */
class AppPickerActivity : Activity() {
    companion object {
        const val MAX_SLOTS = 6
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val selected = ArrayList<String>()
    private var allApps: List<AppItem> = emptyList()
    private var filtered: List<AppItem> = emptyList()
    private var queryText: String = ""

    private lateinit var stripRow: LinearLayout
    private lateinit var gridView: GridView
    private lateinit var adapter: AppGridAdapter
    private lateinit var countLabel: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        selected.addAll(Prefs.homeSlots(this).take(MAX_SLOTS))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        // Top bar: "Añadir" + "Listo"
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(12))
        }
        val titleTv = TextView(this).apply {
            text = "Añadir"
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        countLabel = TextView(this).apply {
            setTextColor(Color.parseColor("#9E9E9E"))
            textSize = 13f
            setPadding(0, 0, dp(14), 0)
        }
        val doneBtn = TextView(this).apply {
            text = "Listo"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2979FF"))
                cornerRadius = dp(18).toFloat()
            }
            setOnClickListener {
                Prefs.setHomeSlots(this@AppPickerActivity, selected)
                setResult(RESULT_OK)
                finish()
            }
        }
        topBar.addView(titleTv)
        topBar.addView(countLabel)
        topBar.addView(doneBtn)
        root.addView(topBar)

        // Top strip: 6 outlined slots with red "-" badge on filled ones
        stripRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(14))
        }
        root.addView(stripRow)

        // Search bar: "Buscar aplicaciones"
        val searchBox = EditText(this).apply {
            hint = "Buscar aplicaciones"
            setHintTextColor(Color.parseColor("#888888"))
            setTextColor(Color.WHITE)
            textSize = 14f
            isSingleLine = true
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1C1C1C"))
                setStroke(dp(1), Color.parseColor("#333333"))
                cornerRadius = dp(22).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    queryText = s?.toString()?.trim().orEmpty()
                    applyFilter()
                }
            })
        }
        root.addView(searchBox)

        // 4-column grid of launchable apps
        adapter = AppGridAdapter()
        gridView = GridView(this).apply {
            numColumns = 4
            verticalSpacing = dp(14)
            horizontalSpacing = dp(8)
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            adapter = this@AppPickerActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val item = filtered.getOrNull(position) ?: return@setOnItemClickListener
                toggleSelection(item.pkg)
            }
        }
        root.addView(gridView)

        setContentView(root)
        refreshTopStrip()

        worker.execute {
            val loaded = Apps.launchableApps(applicationContext, withIcons = true)
            runOnUiThread {
                allApps = loaded
                applyFilter()
                refreshTopStrip()
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun toggleSelection(pkg: String) {
        if (pkg in selected) {
            selected.remove(pkg)
        } else {
            if (selected.size >= MAX_SLOTS) {
                Toast.makeText(this, "Máximo 6 aplicaciones", Toast.LENGTH_SHORT).show()
                return
            }
            selected.add(pkg)
        }
        refreshTopStrip()
        adapter.notifyDataSetChanged()
    }

    private fun applyFilter() {
        val q = Mp3Repository.normalize(queryText)
        filtered = if (q.isEmpty()) {
            allApps
        } else {
            allApps.filter { Mp3Repository.normalize(it.label).contains(q) || it.pkg.lowercase().contains(q) }
        }
        adapter.notifyDataSetChanged()
    }

    private fun refreshTopStrip() {
        countLabel.text = "${selected.size}/$MAX_SLOTS"
        stripRow.removeAllViews()
        val byPkg = allApps.associateBy { it.pkg }
        for (i in 0 until MAX_SLOTS) {
            val pkg = selected.getOrNull(i)
            val cell = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
            }
            val box = FrameLayout(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER)
                background = GradientDrawable().apply {
                    setColor(if (pkg != null) Color.parseColor("#242424") else Color.parseColor("#121212"))
                    setStroke(dp(1), Color.parseColor("#3D3D3D"))
                    cornerRadius = dp(13).toFloat()
                }
            }
            if (pkg != null) {
                val app = byPkg[pkg] ?: Apps.loadAppItem(this, pkg)
                val iv = ImageView(this).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    app?.icon?.let { setImageDrawable(it) }
                }
                box.addView(iv)
                cell.addView(box)

                // Red circular "-" badge on top-right
                val minus = TextView(this).apply {
                    text = "−"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#E53935"))
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.END)
                }
                cell.addView(minus)
                cell.setOnClickListener { toggleSelection(pkg) }
            } else {
                cell.addView(box)
            }
            stripRow.addView(cell)
        }
    }

    private inner class AppGridAdapter : BaseAdapter() {
        override fun getCount(): Int = filtered.size
        override fun getItem(position: Int): Any = filtered[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = filtered[position]
            val isSel = item.pkg in selected

            val container = LinearLayout(this@AppPickerActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }

            val iconFrame = FrameLayout(this@AppPickerActivity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            }

            val iconBg = FrameLayout(this@AppPickerActivity).apply {
                layoutParams = FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER)
                background = GradientDrawable().apply {
                    setColor(if (isSel) Color.parseColor("#2A2A2A") else Color.parseColor("#1A1A1A"))
                    if (isSel) setStroke(dp(1), Color.parseColor("#2979FF"))
                    cornerRadius = dp(14).toFloat()
                }
            }
            val iv = ImageView(this@AppPickerActivity).apply {
                layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
                scaleType = ImageView.ScaleType.FIT_CENTER
                item.icon?.let { setImageDrawable(it) }
            }
            iconBg.addView(iv)
            iconFrame.addView(iconBg)

            if (isSel) {
                val badge = TextView(this@AppPickerActivity).apply {
                    text = "✓"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#2979FF"))
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(19), dp(19), Gravity.TOP or Gravity.END)
                }
                iconFrame.addView(badge)
            }

            val label = TextView(this@AppPickerActivity).apply {
                text = item.label
                setTextColor(if (isSel) Color.WHITE else Color.parseColor("#CCCCCC"))
                textSize = 11.5f
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(5) }
            }

            container.addView(iconFrame)
            container.addView(label)
            return container
        }
    }
}
