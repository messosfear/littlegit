package io.github.messosfear.littlegit.ui

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.messosfear.littlegit.di.AppContainer

val LocalAppContainer = staticCompositionLocalOf<AppContainer> {
    error("AppContainer has not been provided")
}
