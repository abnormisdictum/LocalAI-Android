package app.localchat.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import app.localchat.R
import app.localchat.core.Branding

/**
 * The server's logo, as set in LocalAI. Until the server answers, or when its logo is a kind Android
 * can't draw (such as SVG), LocalAI's own logo bundled in the app stands in.
 */
@Composable
fun BrandLogo(branding: Branding, size: Dp, modifier: Modifier = Modifier) {
    val image = remember(branding.logo) {
        branding.logo?.let { bytes -> runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull() }
    }
    Image(
        painter = image?.let(::BitmapPainter) ?: painterResource(R.drawable.brand_logo),
        contentDescription = branding.name,
        modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
    )
}
