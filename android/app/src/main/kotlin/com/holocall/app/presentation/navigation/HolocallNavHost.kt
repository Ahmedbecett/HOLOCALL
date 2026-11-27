package com.holocall.app.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.holocall.app.presentation.navigation.route.AuthRoutes
import com.holocall.app.presentation.navigation.route.MainRoutes

/**
 * Main navigation host for the HOLOCALL application.
 * Manages navigation between authentication and main app flows.
 */
@Composable
fun HolocallNavHost(
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = AuthRoutes.Splash.route,
    ) {
        // Authentication flow
        composable(AuthRoutes.Splash.route) {
            // Splash Screen
        }

        composable(AuthRoutes.Welcome.route) {
            // Welcome Screen
        }

        composable(AuthRoutes.Register.route) {
            // Register Screen
        }

        composable(AuthRoutes.Login.route) {
            // Login Screen
        }

        // Main app flow
        composable(MainRoutes.Home.route) {
            // Home Screen
        }

        composable(MainRoutes.Contacts.route) {
            // Contacts Screen
        }

        composable(MainRoutes.Calls.route) {
            // Calls History Screen
        }

        composable(MainRoutes.Messages.route) {
            // Messages List Screen
        }

        composable(MainRoutes.Profile.route) {
            // Profile Screen
        }

        composable(MainRoutes.Settings.route) {
            // Settings Screen
        }

        composable(MainRoutes.AvatarCreation.route) {
            // Avatar Creation Screen
        }

        composable(MainRoutes.AvatarPreview.route) {
            // Avatar Preview Screen
        }
    }
}
