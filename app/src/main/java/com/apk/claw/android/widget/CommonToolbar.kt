package com.apk.claw.android.widget

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.constraintlayout.widget.ConstraintLayout
import com.apk.claw.android.R

/**
 * 通用 Toolbar 组件
 * 支持：标题、左侧返回按钮、右侧操作按钮/图标
 */
class CommonToolbar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val tvTitle: TextView
    private val ivBack: ImageView
    private val ivAction: ImageView
    private val tvAction: TextView
    private val actionContainer: View

    var onBackClick: (() -> Unit)? = null
    var onActionClick: (() -> Unit)? = null

    private var isTitleCentered = true

    init {
        LayoutInflater.from(context).inflate(R.layout.common_toolbar, this, true)

        tvTitle = findViewById(R.id.tvTitle)
        ivBack = findViewById(R.id.ivBack)
        ivAction = findViewById(R.id.ivAction)
        tvAction = findViewById(R.id.tvAction)
        actionContainer = findViewById(R.id.actionContainer)

        ivBack.visibility = GONE
        ivAction.visibility = GONE
        tvAction.visibility = GONE
        actionContainer.visibility = GONE

        ivBack.setOnClickListener { onBackClick?.invoke() }
        ivAction.setOnClickListener { onActionClick?.invoke() }
        actionContainer.setOnClickListener { onActionClick?.invoke() }
        tvAction.setOnClickListener { onActionClick?.invoke() }
    }

    fun setTitle(title: CharSequence?) {
        tvTitle.text = title
    }

    fun setTitleColor(color: Int) {
        tvTitle.setTextColor(color)
    }

    fun setTitleCentered(centered: Boolean) {
        isTitleCentered = centered
        updateTitleLayout()
    }

    private fun updateTitleLayout() {
        val params = tvTitle.layoutParams as ConstraintLayout.LayoutParams
        if (isTitleCentered) {
            params.width = ConstraintLayout.LayoutParams.WRAP_CONTENT
            params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            params.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            params.startToEnd = View.NO_ID
            params.endToStart = View.NO_ID
            params.marginStart = 0
            params.marginEnd = 0
            tvTitle.gravity = android.view.Gravity.CENTER
            tvTitle.textSize = 18f
        } else {
            params.width = 0
            params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            params.endToEnd = View.NO_ID
            params.startToEnd = if (ivBack.visibility == VISIBLE) R.id.ivBack else View.NO_ID
            params.endToStart = if (actionContainer.visibility == VISIBLE) R.id.actionContainer else View.NO_ID
            params.marginStart = if (ivBack.visibility == VISIBLE) 8.dp else 0
            params.marginEnd = if (actionContainer.visibility == VISIBLE) 12.dp else 0
            tvTitle.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            tvTitle.textSize = 24f
        }
        tvTitle.layoutParams = params
    }

    fun showBackButton(show: Boolean = true, listener: (() -> Unit)? = null) {
        ivBack.visibility = if (show) VISIBLE else GONE
        listener?.let { onBackClick = it }
        updateTitleLayout()
    }

    fun setBackIcon(@DrawableRes iconRes: Int) {
        ivBack.setImageResource(iconRes)
    }

    fun setActionIcon(@DrawableRes iconRes: Int, listener: (() -> Unit)? = null) {
        ivAction.setImageResource(iconRes)
        actionContainer.visibility = VISIBLE
        ivAction.visibility = VISIBLE
        tvAction.visibility = GONE
        listener?.let { onActionClick = it }
        updateTitleLayout()
    }

    fun setActionText(text: CharSequence?, listener: (() -> Unit)? = null) {
        tvAction.text = text
        tvAction.visibility = if (text.isNullOrEmpty()) GONE else VISIBLE
        ivAction.visibility = GONE
        actionContainer.visibility = GONE
        listener?.let { onActionClick = it }
        updateTitleLayout()
    }

    fun setActionTextColor(color: Int) {
        tvAction.setTextColor(color)
    }

    fun hideAction() {
        ivAction.visibility = GONE
        tvAction.visibility = GONE
        actionContainer.visibility = GONE
        updateTitleLayout()
    }

    fun isTitleCentered(): Boolean = isTitleCentered

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()
}
