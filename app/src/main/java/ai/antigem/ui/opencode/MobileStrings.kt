package ai.antigem.ui.opencode

import ai.antigem.i18n.LanguageManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import android.content.res.Configuration
import java.util.Locale

/** Respect an explicit choice in the language picker, including English on a Russian phone. */
@Composable
internal fun mobileString(@StringRes id: Int, vararg arguments: Any): String {
    val context = LocalContext.current
    val current = LocalConfiguration.current
    val language = LanguageManager.mobileLanguage()
    val resources = remember(context, current, language) {
        if (language == null || current.locales[0].language == language) context.resources
        else context.createConfigurationContext(Configuration(current).apply {
            setLocale(Locale.forLanguageTag(language))
        }).resources
    }
    return resources.getString(id, *arguments)
}
