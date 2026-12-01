package com.holocall.design.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.holocall.design.theme.HolocallColors

/**
 * HOLOCALL bottom navigation — one bar across Home | Contacts | Calls |
 * Messages | Profile (tabs are plain string keys so feature modules can
 * use this without depending on the app module).
 */
object NavTabs {
    const val HOME = "home"
    const val CONTACTS = "contacts"
    const val CALLS = "calls"
    const val MESSAGES = "messages"
    const val PROFILE = "profile"
}

@Composable
fun HolocallNavBar(
    selectedTab: String,
    onNavigateTab: (String) -> Unit,
    unreadMessages: Int = 0,
) {
    NavigationBar(containerColor = HolocallColors.SecondaryBackground) {
        NavigationBarItem(
            selected = selectedTab == NavTabs.HOME,
            onClick = { onNavigateTab(NavTabs.HOME) },
            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
            label = { Text("Home") },
            colors = navColors(),
        )
        NavigationBarItem(
            selected = selectedTab == NavTabs.CONTACTS,
            onClick = { onNavigateTab(NavTabs.CONTACTS) },
            icon = { Icon(Icons.Default.People, contentDescription = "Contacts") },
            label = { Text("Contacts") },
            colors = navColors(),
        )
        NavigationBarItem(
            selected = selectedTab == NavTabs.CALLS,
            onClick = { onNavigateTab(NavTabs.CALLS) },
            icon = { Icon(Icons.Default.Phone, contentDescription = "Calls") },
            label = { Text("Calls") },
            colors = navColors(),
        )
        NavigationBarItem(
            selected = selectedTab == NavTabs.MESSAGES,
            onClick = { onNavigateTab(NavTabs.MESSAGES) },
            icon = {
                if (unreadMessages > 0) {
                    androidx.compose.material3.Badge(
                        containerColor = HolocallColors.Error,
                    ) {
                        Text(unreadMessages.toString())
                    }
                }
                Icon(Icons.Default.Message, contentDescription = "Messages")
            },
            label = { Text("Messages") },
            colors = navColors(),
        )
        NavigationBarItem(
            selected = selectedTab == NavTabs.PROFILE,
            onClick = { onNavigateTab(NavTabs.PROFILE) },
            icon = { Icon(Icons.Default.Person, contentDescription = "Profile") },
            label = { Text("Profile") },
            colors = navColors(),
        )
    }
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = HolocallColors.PrimaryBlue,
    selectedTextColor = HolocallColors.PrimaryBlue,
    unselectedIconColor = HolocallColors.TextSecondary,
    unselectedTextColor = HolocallColors.TextSecondary,
)
