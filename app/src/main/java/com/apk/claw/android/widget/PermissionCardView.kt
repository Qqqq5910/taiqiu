package com.apk.claw.android.widget

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import com.apk.claw.android.R

class PermissionCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : CardView(context, attrs, defStyleAttr) {

    private val ivIcon: ImageView
    private val tvTitle: TextView
    private val tvSubtitle: TextView
    private val subItemContainer: LinearLayout
    private val switchContainer: FrameLayout
    private val switchThumb: View

    init {
        radius = dpToPx(24f)
        cardElevation = 0f
        useCompatPadding = false
        preventCornerOverlap = true
        setCardBackgroundColor(ContextCompat.getColor(context, R.color.colorPermissionCardBackground))

        LayoutInflater.from(context).inflate(R.layout.widget_permission_card, this, true)

        ivIcon = findViewById(R.id.ivIcon)
        tvTitle = findViewById(R.id.tvTitle)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        subItemContainer = findViewById(R.id.subItemContainer)
        switchContainer = findViewById(R.id.switchContainer)
        switchThumb = findViewById(R.id.switchThumb)

        attrs?.let {
            val ta = context.obtainStyledAttributes(it, R.styleable.PermissionCardView)
            ta.getResourceId(R.styleable.PermissionCardView_cardIcon, 0).takeIf { iconRes -> iconRes != 0 }
                ?.let { ivIcon.setImageResource(it) }
            ta.getString(R.styleable.PermissionCardView_cardTitle)?.let { tvTitle.text = it }
            ta.getString(R.styleable.PermissionCardView_cardSubtitle)?.let { tvSubtitle.text = it }
            ta.recycle()
        }
    }

    data class SubItem(
        val text: String,
        val enabled: Boolean,
        val onClick: (() -> Unit)? = null,
    )

    fun setPermissionEnabled(enabled: Boolean) {
        if (enabled) {
            switchContainer.setBackgroundResource(R.drawable.bg_permission_switch_on)
            (switchThumb.layoutParams as FrameLayout.LayoutParams).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                switchThumb.layoutParams = this
            }
        } else {
            switchContainer.setBackgroundResource(R.drawable.bg_permission_switch_off)
            (switchThumb.layoutParams as FrameLayout.LayoutParams).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                switchThumb.layoutParams = this
            }
        }
    }

    fun setSubItems(items: List<SubItem>) {
        subItemContainer.removeAllViews()
        subItemContainer.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        items.forEachIndexed { index, item ->
            subItemContainer.addView(createSubItemView(item, index > 0))
        }
    }

    fun setSubItemViews(views: List<View>) {
        subItemContainer.removeAllViews()
        subItemContainer.visibility = if (views.isEmpty()) View.GONE else View.VISIBLE
        views.forEach { subItemContainer.addView(it) }
    }

    fun createSubItemTextView(
        text: String,
        enabled: Boolean,
        addTopMargin: Boolean = false,
        startMarginDp: Float = 0f,
        onClick: (() -> Unit)? = null,
    ): TextView {
        return TextView(context).apply {
            this.text = if (enabled) "✓ $text" else "• $text"
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (enabled) R.color.colorPermissionSwitchOn else R.color.colorTextPrimary
                )
            )
            textSize = 12f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dpToPxInt(startMarginDp)
                if (addTopMargin) topMargin = dpToPxInt(4f)
            }
        }
    }

    fun createSubItemDescriptionView(text: String, addTopMargin: Boolean = false): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(ContextCompat.getColor(context, R.color.colorTextPrimary))
            textSize = 12f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (addTopMargin) topMargin = dpToPxInt(4f)
            }
        }
    }

    private fun createSubItemView(item: SubItem, addTopMargin: Boolean): TextView {
        return createSubItemTextView(
            text = item.text,
            enabled = item.enabled,
            addTopMargin = addTopMargin,
            onClick = item.onClick,
        )
    }

    private fun dpToPx(dp: Float): Float {
        return dp * resources.displayMetrics.density
    }

    private fun dpToPxInt(dp: Float): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }
}
