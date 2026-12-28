package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.Modifier

/** Cards make room and close up smoothly as others come and go. */
internal fun LazyItemScope.glide(): Modifier = Modifier.animateItem()
