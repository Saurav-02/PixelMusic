package com.saurav.pixelmusic.presentation.components

import androidx.compose.runtime.Composable

@Composable
fun DailyMixMenu(
    onDismiss: () -> Unit,
    onApplyPrompt: (String) -> Unit,
    isLoading: Boolean
) {
    CreateAiPlaylistDialog(
        visible = true,
        isGenerating = isLoading,
        error = null,
        onDismiss = onDismiss,
        onGenerate = { _, prompt, _, _ ->
            onApplyPrompt(prompt)
        }
    )
}
