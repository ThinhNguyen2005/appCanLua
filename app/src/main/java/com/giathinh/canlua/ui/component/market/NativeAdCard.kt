package com.giathinh.canlua.ui.component.market

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.giathinh.canlua.R
import com.giathinh.canlua.ui.theme.AppColors
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView

/**
 * Thẻ quảng cáo tự nhiên (AdMob NativeAdCard) hỗ trợ 3 biến thể mật độ:
 *  - [NativeAdStyle.STANDARD]: card đầy đủ (Tab Tôi).
 *  - [NativeAdStyle.FEED_INLINE]: card ngang gọn xen kẽ danh sách phiếu cân & sổ giao dịch.
 *  - [NativeAdStyle.NOTIFICATION_STRIP]: dải thông báo mảnh (~72dp) cho Thị trường, Bảng giá & AI Chat.
 *
 * Tuân thủ nghiêm ngặt chính sách GMA SDK: KHÔNG gắn Modifier.clickable tự viết lên card.
 */
@Composable
fun NativeAdCard(
    nativeAd: NativeAd,
    modifier: Modifier = Modifier,
    style: NativeAdStyle = NativeAdStyle.STANDARD
) {
    val cardBg = AppColors.CardBg
    val textPrimary = AppColors.TextPrimary
    val textSecondary = AppColors.TextSecondary
    val greenPrimary = AppColors.GreenPrimary
    val onGreenPrimary = AppColors.OnGreenPrimary
    val goldAccent = AppColors.GoldAccent
    val density = LocalDensity.current.density

    val cardBgArgb = cardBg.toArgb()
    val goldStrokeArgb = goldAccent.copy(alpha = 0.35f).toArgb()
    val greenPrimaryArgb = greenPrimary.toArgb()
    val onGreenPrimaryArgb = onGreenPrimary.toArgb()
    val cornerDp = if (style == NativeAdStyle.NOTIFICATION_STRIP) 14f else 16f

    val backgroundDrawable = remember(cardBgArgb, goldStrokeArgb, density, cornerDp) {
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerDp * density
            setColor(cardBgArgb)
            setStroke((1 * density).toInt(), goldStrokeArgb)
        }
    }
    val ctaDrawable = remember(greenPrimaryArgb, density) {
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 8f * density
            setColor(greenPrimaryArgb)
        }
    }

    val layoutRes = when (style) {
        NativeAdStyle.STANDARD -> R.layout.view_native_ad
        NativeAdStyle.FEED_INLINE -> R.layout.view_native_ad_feed
        NativeAdStyle.NOTIFICATION_STRIP -> R.layout.view_native_ad_strip
    }

    key(style) {
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { context ->
                LayoutInflater.from(context).inflate(layoutRes, null, false)
            },
            update = { rootView ->
                val adView = rootView as? NativeAdView ?: return@AndroidView
                val tvHeadline = adView.findViewById<TextView>(R.id.ad_headline)
                val tvAdvertiser = adView.findViewById<TextView>(R.id.ad_advertiser)
                val tvBody = adView.findViewById<TextView>(R.id.ad_body)
                val tvPrice = adView.findViewById<TextView>(R.id.ad_price)
                val btnCta = adView.findViewById<Button>(R.id.ad_call_to_action)

                if (adView.background !== backgroundDrawable) {
                    adView.background = backgroundDrawable
                }
                if (btnCta != null && btnCta.background !== ctaDrawable) {
                    btnCta.background = ctaDrawable
                }

                tvHeadline?.setTextColor(textPrimary.toArgb())
                tvBody?.setTextColor(textSecondary.toArgb())
                tvAdvertiser?.setTextColor(greenPrimaryArgb)
                tvPrice?.setTextColor(goldAccent.toArgb())
                btnCta?.setTextColor(onGreenPrimaryArgb)

                if (adView.tag !== nativeAd) {
                    bindNativeAd(adView, nativeAd, style)
                }
            }
        )
    }
}

private fun TextView?.bindOptionalText(value: String?) {
    if (this == null) return
    if (value.isNullOrBlank()) {
        visibility = View.GONE
    } else {
        visibility = View.VISIBLE
        text = value
    }
}

private fun bindNativeAd(
    adView: NativeAdView,
    nativeAd: NativeAd,
    style: NativeAdStyle
) {
    val ivIcon = adView.findViewById<ImageView>(R.id.ad_app_icon)
    val tvHeadline = adView.findViewById<TextView>(R.id.ad_headline)
    val tvAdvertiser = adView.findViewById<TextView>(R.id.ad_advertiser)
    val tvBody = adView.findViewById<TextView>(R.id.ad_body)
    val tvPrice = adView.findViewById<TextView>(R.id.ad_price)
    val tvStore = adView.findViewById<TextView>(R.id.ad_store)
    val btnCta = adView.findViewById<Button>(R.id.ad_call_to_action)
    val mediaView = adView.findViewById<MediaView>(R.id.ad_media)

    adView.headlineView = tvHeadline
    adView.bodyView = tvBody
    adView.callToActionView = btnCta
    adView.iconView = ivIcon
    adView.advertiserView = tvAdvertiser
    adView.priceView = tvPrice
    adView.storeView = tvStore

    tvHeadline?.text = nativeAd.headline

    val advertiser = nativeAd.advertiser ?: nativeAd.store
    if (style == NativeAdStyle.NOTIFICATION_STRIP) {
        val stripSummary = nativeAd.body?.takeIf { it.isNotBlank() } ?: advertiser
        tvBody.bindOptionalText(stripSummary)
        tvAdvertiser?.visibility = View.GONE
    } else {
        tvBody.bindOptionalText(nativeAd.body)
        tvAdvertiser.bindOptionalText(advertiser)
    }

    val icon = nativeAd.icon
    if (icon?.drawable != null) {
        ivIcon?.visibility = View.VISIBLE
        ivIcon?.setImageDrawable(icon.drawable)
    } else {
        ivIcon?.visibility = View.GONE
    }

    tvPrice.bindOptionalText(nativeAd.price)
    tvStore.bindOptionalText(nativeAd.store?.takeUnless { it == advertiser })
    btnCta.bindOptionalText(nativeAd.callToAction)

    if (mediaView != null) {
        val mediaContent = nativeAd.mediaContent
        val hasMedia = mediaContent.hasVideoContent || mediaContent.mainImage != null
        mediaView.visibility = if (hasMedia) View.VISIBLE else View.GONE
        adView.registerNativeAd(nativeAd, mediaView)
    } else {
        adView.registerNativeAd(nativeAd, null)
    }
    adView.tag = nativeAd
}
