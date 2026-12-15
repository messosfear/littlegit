package io.github.messosfear.littlegit.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.messosfear.littlegit.di.AppContainer
import io.github.messosfear.littlegit.ui.clone.CloneScreen
import io.github.messosfear.littlegit.ui.editor.EditorScreen
import io.github.messosfear.littlegit.ui.repo.RepoDetailScreen
import io.github.messosfear.littlegit.ui.repos.ReposScreen
import io.github.messosfear.littlegit.ui.settings.SettingsScreen

object Routes {
    const val REPOS = "repos"
    const val CLONE = "clone"
    const val SETTINGS = "settings"
    const val REPO = "repo/{path}"
    const val EDITOR = "editor/{path}/{file}"

    fun repo(path: String): String = "repo/${Uri.encode(path, "")}"

    fun editor(path: String, file: String): String = "editor/${Uri.encode(path, "")}/${Uri.encode(file, "")}"
}

@Composable
fun LittleGitNavHost(container: AppContainer) {
    val navController = rememberNavController()

    CompositionLocalProvider(LocalAppContainer provides container) {
        NavHost(navController = navController, startDestination = Routes.REPOS) {
            composable(Routes.REPOS) {
                ReposScreen(
                    onOpenRepo = { navController.navigate(Routes.repo(it)) },
                    onClone = { navController.navigate(Routes.CLONE) },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }

            composable(Routes.CLONE) {
                CloneScreen(
                    onBack = { navController.popBackStack() },
                    onCloned = { path ->
                        navController.popBackStack()
                        navController.navigate(Routes.repo(path))
                    },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.REPO,
                arguments = listOf(navArgument("path") { type = NavType.StringType }),
            ) { entry ->
                val path = entry.arguments?.getString("path")?.let(Uri::decode) ?: return@composable
                RepoDetailScreen(
                    repoPath = path,
                    onBack = { navController.popBackStack() },
                    onOpenFile = { repo, file -> navController.navigate(Routes.editor(repo, file)) },
                )
            }

            composable(
                route = Routes.EDITOR,
                arguments = listOf(
                    navArgument("path") { type = NavType.StringType },
                    navArgument("file") { type = NavType.StringType },
                ),
            ) { entry ->
                val path = entry.arguments?.getString("path")?.let(Uri::decode) ?: return@composable
                val file = entry.arguments?.getString("file")?.let(Uri::decode) ?: return@composable
                EditorScreen(
                    repoPath = path,
                    filePath = file,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
