package dev.caraalink.ui

import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import dev.caraalink.ui.theme.Dash
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.aditixl7.BuildConfig
import dev.aditixl7.R

private const val AUTHOR_URL = "https://github.com/aditianurulhuda-beep/AA-Bridge-XL7"
private const val UPSTREAM_URL = "https://github.com/alimorgaan/AA-Bridge"
private const val CREDIT_URL = "https://github.com/JObersi10/CarAALink"
private const val LICENSE_URL = "https://github.com/aditianurulhuda-beep/AA-Bridge-XL7/blob/main/LICENSE"
private const val SOURCE_URL = "https://github.com/aditianurulhuda-beep/AA-Bridge-XL7"

@Composable
fun AboutScreen(onBack: () -> Unit, onChangelog: () -> Unit = {}) {
    SubScreen(stringResource(R.string.settings_about), onBack, tag = UiTags.ABOUT_SCREEN) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier.size(72.dp).background(
                    colorResource(R.color.ic_launcher_background),
                    RoundedCornerShape(16.dp),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(72.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = Dash.Text)
            Text(
                stringResource(R.string.about_build, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHA),
                style = MaterialTheme.typography.bodyLarge,
                color = Dash.Muted,
            )
            Spacer(Modifier.height(20.dp))
            Link(stringResource(R.string.made_by), AUTHOR_URL)
            Link(stringResource(R.string.about_based_on), UPSTREAM_URL)
            Link(stringResource(R.string.about_credit), CREDIT_URL)
            Link(stringResource(R.string.about_license), LICENSE_URL)
            Link(stringResource(R.string.about_source), SOURCE_URL)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.changelog_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { onChangelog() }.padding(vertical = 10.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.about_modified),
                style = MaterialTheme.typography.bodyMedium,
                color = Dash.Muted,
            )
            Text(
                stringResource(R.string.about_ai_assist),
                style = MaterialTheme.typography.bodyMedium,
                color = Dash.Muted,
            )
            // Release builds hide the log export here instead of on the home screen.
            if (!BuildConfig.DEBUG) {
                Spacer(Modifier.height(12.dp))
                SendLogsLink()
            }
        }
    }
}

@Composable
private fun Link(label: String, url: String) {
    val uriHandler = LocalUriHandler.current
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable { runCatching { uriHandler.openUri(url) } }.padding(vertical = 10.dp),
    )
}
