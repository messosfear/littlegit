package io.github.messosfear.littlegit

import android.app.Application
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.editor.EditorLanguageSupport

class LittleGitApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        EditorLanguageSupport.initialize(this)
    }
}
