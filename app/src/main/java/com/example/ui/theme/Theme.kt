/*
 * Temporary bridge delegating template MyApplicationTheme directly to
 * migrated com.example.core.theme.ZangetsuTheme.
 */
package com.example.ui.theme

import androidx.compose.runtime.Composable
import com.example.core.theme.ZangetsuTheme

@Composable
fun MyApplicationTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = true,
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    ZangetsuTheme(content = content)
}
