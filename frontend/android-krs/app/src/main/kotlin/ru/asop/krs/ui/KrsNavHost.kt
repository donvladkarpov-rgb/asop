package ru.asop.krs.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ru.asop.krs.ui.screen.CheckScreen
import ru.asop.krs.ui.screen.HomeScreen
import ru.asop.krs.ui.screen.LoginScreen
import ru.asop.krs.ui.screen.TasksScreen

@Composable
fun KrsNavHost(activity: Activity) {
    val navController = rememberNavController()
    val viewModel: KrsViewModel = viewModel(factory = KrsViewModelFactory(activity))
    val startDestination = if (viewModel.controllerIdentity == null) "login" else "home"

    NavHost(navController = navController, startDestination = startDestination) {
        composable("login") {
            LoginScreen(
                viewModel = viewModel,
                activity = activity,
                onLoggedIn = {
                    navController.navigate("home") {
                        popUpTo("login") { inclusive = true }
                    }
                }
            )
        }
        composable("home") {
            HomeScreen(
                viewModel = viewModel,
                activity = activity,
                onCheckClick = { navController.navigate("check") },
                onTasksClick = { navController.navigate("tasks") },
                onLogout = {
                    viewModel.logout()
                    navController.navigate("login") {
                        popUpTo("home") { inclusive = true }
                    }
                }
            )
        }
        composable("check") {
            CheckScreen(
                viewModel = viewModel,
                activity = activity,
                onBack = { navController.popBackStack() }
            )
        }
        composable("tasks") {
            TasksScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
    }
}
