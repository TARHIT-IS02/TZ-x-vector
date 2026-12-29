package com.tzerone.tzphotoedit.expiry

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.ui.SettingsDialogController.CreditVectorKind
import com.tzerone.tzphotoedit.ui.SettingsDialogController.CreditVectorView
import com.tzerone.tzphotoedit.ui.ThemeManager
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dedicated translucent lock screen matching the existing Credit popup design verbatim.
 * - No screenOrientation set (prevents Android 8.0 translucent crash).
 * - No close button, no tap-outside dismiss.
 * - Back button / predictive back gesture only minimizes the app (moveTaskToBack(true)).
 * - Closes automatically only when ExpiryManager unlocks.
 */
class ExpiredActivity : AppCompatActivity() {

    private var rootOverlay: FrameLayout? = null
    private var lastSystemInsetsTop = 0
    private var lastSystemInsetsBottom = 0
    private var lastSystemInsetsLeft = 0
    private var lastSystemInsetsRight = 0

    private val expiryStateListener: (Boolean) -> Unit = { isNowExpired ->
        if (!isNowExpired && !isFinishing && !isDestroyed) {
            finishWithoutAnimation()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ExpiryManager.isExpired()) {
            finishWithoutAnimation()
            return
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0f)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)

        buildExpiryUi()
        hideKeyboard()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })

        ExpiryManager.addListener(expiryStateListener)
    }

    override fun onResume() {
        super.onResume()
        hideKeyboard()
        if (!ExpiryManager.isExpired()) {
            finishWithoutAnimation()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        buildExpiryUi()
    }

    override fun onDestroy() {
        ExpiryManager.removeListener(expiryStateListener)
        super.onDestroy()
    }

    private fun finishWithoutAnimation() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val token = currentFocus?.windowToken ?: window.decorView.windowToken
        runCatching { imm.hideSoftInputFromWindow(token, 0) }
    }

    private fun openExternalLink(url: String) {
        val opened = runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            true
        }.getOrDefault(false)
        if (!opened) {
            Toast.makeText(this, url, Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildExpiryUi() {
        val d = ThemeManager.isDark(this)
        val dm = resources.displayMetrics
        fun dp(v: Int): Int = (v * dm.density).roundToInt()
        fun dpF(v: Float): Float = v * dm.density

        val accent = ThemeManager.accentPrimary(d)
        val accentBlue = ThemeManager.accentBlue(d)
        val inkColor = ThemeManager.textPrimary(d)
        val bodyTextColor = ThemeManager.textSecondary(d)
        val socialBg = ThemeManager.cardElevatedBg(d)
        val socialBorder = ThemeManager.borderColor(d)
        val socialDefaultTint = ThemeManager.iconInactive(d)

        val dangerRed = Color.parseColor("#E11D48")
        val dangerBg = if (d) Color.parseColor("#2B1218") else Color.parseColor("#FFF1F2")
        val dangerBorder = if (d) Color.parseColor("#7F1D32") else Color.parseColor("#FECDD3")
        val telegramBlue = Color.parseColor("#26A5E4")

        val availW = (dm.widthPixels - lastSystemInsetsLeft - lastSystemInsetsRight - dp(24)).coerceAtLeast(dp(240))
        val availH = (dm.heightPixels - lastSystemInsetsTop - lastSystemInsetsBottom - dp(24)).coerceAtLeast(dp(260))
        val popupW = min(ThemeManager.standardPopupWidth(this), availW)
        val popupH = min(ThemeManager.standardPopupDialogHeight(this), availH)
        val cornerRad = dp(14).toFloat()

        // Full-screen touch/focus/key blocker (no tap-outside dismiss)
        val overlay = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(lastSystemInsetsLeft, lastSystemInsetsTop, lastSystemInsetsRight, lastSystemInsetsBottom)
            setOnClickListener { /* Consume outside clicks intentionally */ }
        }
        rootOverlay = overlay

        val rootCard = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(ThemeManager.cardBg(d))
                cornerRadius = cornerRad
                if (d) setStroke(dp(1), ThemeManager.dividerColor(true))
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (view.width > 0 && view.height > 0) {
                        outline.setRoundRect(0, 0, view.width, view.height, cornerRad)
                    }
                }
            }
            layoutParams = FrameLayout.LayoutParams(popupW, popupH, Gravity.CENTER)
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val contentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // 1. App logo
        val logoIcon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                bottomMargin = dp(12)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#1966C2"))
            }
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.mipmap.ic_launcher)
            contentDescription = getString(R.string.app_name)
        }
        contentCol.addView(logoIcon)

        // 2. "TZ Photo Edit"
        contentCol.addView(TextView(this).apply {
            text = "TZ Photo Edit"
            textSize = 24f
            letterSpacing = 0.03f
            gravity = Gravity.CENTER
            setTextColor(inkColor)
            typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(Typeface.DEFAULT, 800, false)
            } else {
                Typeface.DEFAULT_BOLD
            }
        })

        fun createAccentBar(topDp: Int, bottomDp: Int): View = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(4)).apply {
                topMargin = dp(topDp)
                bottomMargin = dp(bottomDp)
            }
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(accent, accentBlue)
            ).apply {
                cornerRadius = dpF(4f)
            }
        }

        // 3. Blue gradient line
        contentCol.addView(createAccentBar(topDp = 10, bottomDp = 14))

        // 4. Red box (red border, soft red tint, warning icon) + red bold title
        val warningBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(dangerBg)
                cornerRadius = dpF(12f)
                setStroke(dp(1), dangerBorder)
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
            addView(WarningTriangleIconView(this@ExpiredActivity, dangerRed).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginEnd = dp(8)
                }
            })
            addView(TextView(this@ExpiredActivity).apply {
                text = "This App Has Expired"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(dangerRed)
            })
        }
        contentCol.addView(warningBox)

        // 5. Expiry message
        contentCol.addView(TextView(this).apply {
            text = "This version of TZ Photo Edit is no longer available. Join our Telegram channel to download the latest version and keep creating."
            textSize = 13f
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.32f)
            setTextColor(bodyTextColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        })

        // 6. Large full-width Telegram button: "Download New Version" -> DOWNLOAD_URL
        val downloadBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(telegramBlue)
                cornerRadius = dpF(12f)
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14)
            }
            addView(CreditVectorView(
                context = this@ExpiredActivity,
                kind = CreditVectorKind.TELEGRAM,
                baseColor = Color.WHITE,
                highlightColor = Color.WHITE
            ).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginEnd = dp(8)
                }
            })
            addView(TextView(this@ExpiredActivity).apply {
                text = "Download New Version"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            setOnClickListener {
                openExternalLink(ExpiryConfig.DOWNLOAD_URL)
            }
        }
        contentCol.addView(downloadBtn)

        // 7. Blue heading: "About This Update" & 8. Description
        val aboutCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14)
            }
        }
        aboutCol.addView(TextView(this).apply {
            text = "About This Update"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            setPadding(0, 0, 0, dp(5))
        })
        aboutCol.addView(TextView(this).apply {
            text = "The latest TZ Photo Edit is waiting for you on Telegram. It only takes a moment. Thanks for creating with us!"
            textSize = 12.5f
            setLineSpacing(0f, 1.38f)
            setTextColor(bodyTextColor)
        })
        contentCol.addView(aboutCol)

        // 9. Blue gradient line
        contentCol.addView(createAccentBar(topDp = 0, bottomDp = 14))

        // 10. Social media buttons row (exact same links & vectors as Credit popup)
        val socialRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }

        data class SocialSpec(
            val kind: CreditVectorKind,
            val label: String,
            val url: String,
            val brandColor: Int,
            val isInstagramGradient: Boolean = false
        )
        val socials = listOf(
            SocialSpec(CreditVectorKind.FACEBOOK, "Facebook", "https://www.facebook.com/share/1JNygDgz3Z/", Color.parseColor("#1877F2")),
            SocialSpec(CreditVectorKind.INSTAGRAM, "Instagram", "https://www.instagram.com/tzerone01", Color.parseColor("#DD2A7B"), isInstagramGradient = true),
            SocialSpec(CreditVectorKind.YOUTUBE, "YouTube", "https://youtube.com/@tzerone01", Color.parseColor("#FF0000")),
            SocialSpec(CreditVectorKind.TELEGRAM, "Telegram", "https://t.me/tzeron01", Color.parseColor("#26A5E4"))
        )

        socials.forEachIndexed { idx, spec ->
            val iconView = CreditVectorView(
                context = this,
                kind = spec.kind,
                baseColor = socialDefaultTint,
                highlightColor = spec.brandColor,
                useInstagramGradientOnHighlight = spec.isInstagramGradient
            ).apply {
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            }

            val circleBtn = FrameLayout(this).apply {
                contentDescription = spec.label
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(socialBg)
                    setStroke(dp(1), socialBorder)
                }
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                    if (idx < socials.lastIndex) marginEnd = dp(10)
                }
                addView(iconView)
                setOnTouchListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            iconView.setHighlighted(true)
                            iconView.animate().cancel()
                            iconView.animate().scaleX(1.12f).scaleY(1.12f).setDuration(150L).start()
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            iconView.setHighlighted(false)
                            iconView.animate().cancel()
                            iconView.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
                        }
                    }
                    false
                }
                setOnHoverListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_HOVER_ENTER -> {
                            iconView.setHighlighted(true)
                            iconView.animate().cancel()
                            iconView.animate().scaleX(1.12f).scaleY(1.12f).setDuration(150L).start()
                        }
                        MotionEvent.ACTION_HOVER_EXIT -> {
                            iconView.setHighlighted(false)
                            iconView.animate().cancel()
                            iconView.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
                        }
                    }
                    false
                }
                setOnClickListener {
                    openExternalLink(spec.url)
                }
            }
            socialRow.addView(circleBtn)
        }
        contentCol.addView(socialRow)

        // 11. Copyright footer
        contentCol.addView(TextView(this).apply {
            text = "© TZ Photo Edit - Tzerone"
            textSize = 11.5f
            letterSpacing = 0.02f
            gravity = Gravity.CENTER
            alpha = 0.85f
            setTextColor(bodyTextColor)
        })

        scroll.addView(contentCol)
        rootCard.addView(scroll)
        overlay.addView(rootCard)

        setContentView(overlay)

        ViewCompat.setOnApplyWindowInsetsListener(overlay) { v, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            lastSystemInsetsTop = sysBars.top
            lastSystemInsetsBottom = sysBars.bottom
            lastSystemInsetsLeft = sysBars.left
            lastSystemInsetsRight = sysBars.right
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            val newAvailW = (resources.displayMetrics.widthPixels - sysBars.left - sysBars.right - dp(24)).coerceAtLeast(dp(240))
            val newAvailH = (resources.displayMetrics.heightPixels - sysBars.top - sysBars.bottom - dp(24)).coerceAtLeast(dp(260))
            rootCard.layoutParams = (rootCard.layoutParams as FrameLayout.LayoutParams).apply {
                width = min(ThemeManager.standardPopupWidth(this@ExpiredActivity), newAvailW)
                height = min(ThemeManager.standardPopupDialogHeight(this@ExpiredActivity), newAvailH)
            }
            insets
        }
        ViewCompat.requestApplyInsets(overlay)
    }

    private class WarningTriangleIconView(
        context: Context,
        private val tintColor: Int
    ) : View(context) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = tintColor
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = tintColor
        }
        private val triPath = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val sw = (min(w, h) * 0.1f).coerceAtLeast(1.5f)
            strokePaint.strokeWidth = sw

            triPath.reset()
            triPath.moveTo(w * 0.5f, h * 0.14f)
            triPath.lineTo(w * 0.90f, h * 0.84f)
            triPath.lineTo(w * 0.10f, h * 0.84f)
            triPath.close()
            canvas.drawPath(triPath, strokePaint)

            val barRect = RectF(
                w * 0.5f - sw * 0.5f,
                h * 0.36f,
                w * 0.5f + sw * 0.5f,
                h * 0.62f
            )
            canvas.drawRoundRect(barRect, sw * 0.5f, sw * 0.5f, fillPaint)
            canvas.drawCircle(w * 0.5f, h * 0.72f, sw * 0.55f, fillPaint)
        }
    }
}
