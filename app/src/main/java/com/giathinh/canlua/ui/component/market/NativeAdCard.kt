package com.giathinh.canlua.ui.component.market

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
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
 * Thẻ quảng cáo tự nhiên (AdMob NativeAdCard) chính thức — hiển thị asset từ NativeAd thật.
 *
 * Tuân thủ nghiêm ngặt:
 *  - Giữ nhận diện thương hiệu app: CardBg, bo tròn 16dp, viền gold nhẹ phân biệt với NewsCard.
 *  - Chỉ hiển thị nội dung từ assets của Google NativeAd: headline, body, advertiser, icon/media, callToAction.
 *  - Phân biệt rõ ràng với NewsCard qua badge "Quảng cáo" và nút Call To Action riêng.
 *  - KHÔNG gắn Modifier.clickable hay onClick tự viết lên toàn card.
 *  - NativeAdView / Google Mobile Ads SDK tự động đăng ký và xử lý clicks và ghi nhận impressions.
 */
@Composable
fun NativeAdCard(
    nativeAd: NativeAd,
    modifier: Modifier = Modifier
) {
    val cardBg = AppColors.CardBg
    val textPrimary = AppColors.TextPrimary
    val textSecondary = AppColors.TextSecondary
    val greenPrimary = AppColors.GreenPrimary
    val goldAccent = AppColors.GoldAccent
    val density = LocalDensity.current.density

    val cardBgArgb = cardBg.toArgb()
    val goldStrokeArgb = goldAccent.copy(alpha = 0.35f).toArgb()
    val greenPrimaryArgb = greenPrimary.toArgb()

    // Remember GradientDrawables across unrelated recompositions; only rebuild on theme/density changes.
    val backgroundDrawable = remember(cardBgArgb, goldStrokeArgb, density) {
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f * density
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

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { context ->
            LayoutInflater.from(context).inflate(R.layout.view_native_ad, null, false)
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

            if (adView.tag !== nativeAd) {
                bindNativeAd(adView, nativeAd)
            }
        }
    )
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

private fun bindNativeAd(adView: NativeAdView, nativeAd: NativeAd) {
    val ivIcon = adView.findViewById<ImageView>(R.id.ad_app_icon)
    val tvHeadline = adView.findViewById<TextView>(R.id.ad_headline)
    val tvAdvertiser = adView.findViewById<TextView>(R.id.ad_advertiser)
    val tvBody = adView.findViewById<TextView>(R.id.ad_body)
    val tvPrice = adView.findViewById<TextView>(R.id.ad_price)
    val tvStore = adView.findViewById<TextView>(R.id.ad_store)
    val btnCta = adView.findViewById<Button>(R.id.ad_call_to_action)
    val mediaView = adView.findViewById<MediaView>(R.id.ad_media)

    // Đăng ký các view thành phần với NativeAdView
    adView.headlineView = tvHeadline
    adView.bodyView = tvBody
    adView.callToActionView = btnCta
    adView.iconView = ivIcon
    adView.advertiserView = tvAdvertiser
    adView.priceView = tvPrice
    adView.storeView = tvStore

    tvHeadline?.text = nativeAd.headline
    tvBody.bindOptionalText(nativeAd.body)

    val icon = nativeAd.icon
    if (icon?.drawable != null) {
        ivIcon?.visibility = View.VISIBLE
        ivIcon?.setImageDrawable(icon.drawable)
    } else {
        ivIcon?.visibility = View.GONE
    }

    val advertiser = nativeAd.advertiser ?: nativeAd.store
    tvAdvertiser.bindOptionalText(advertiser)
    tvPrice.bindOptionalText(nativeAd.price)
    tvStore.bindOptionalText(nativeAd.store?.takeUnless { it == advertiser })
    btnCta.bindOptionalText(nativeAd.callToAction)

    val mediaContent = nativeAd.mediaContent
    val hasMedia = mediaContent.hasVideoContent || mediaContent.mainImage != null
    if (mediaView != null) {
        mediaView.visibility = if (hasMedia) View.VISIBLE else View.GONE
        // Next-Gen SDK yêu cầu đăng ký NativeAd với MediaView
        adView.registerNativeAd(nativeAd, mediaView)
    } else {
        android.util.Log.w(
            "NativeAdCard",
            "MediaView (R.id.ad_media) is null in layout; cannot register native ad"
        )
    }
    adView.tag = nativeAd
}
