package com.holocall.app.presentation.navigation.route

/**
 * Authentication flow routes.
 */
sealed class AuthRoutes(val route: String) {
    data object Splash : AuthRoutes("splash")
    data object Welcome : AuthRoutes("welcome")
    data object Register : AuthRoutes("register")
    data object Login : AuthRoutes("login")
    data object ForgotPassword : AuthRoutes("forgot_password")
    data object PhoneLogin : AuthRoutes("phone_login")
}
