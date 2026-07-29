package com.apk.claw.android.v2.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.apk.claw.android.v2.feature.template.V2TemplateDestination
import com.apk.claw.android.v2.feature.template.V2TemplateRoute

@Composable
fun rememberV2NavController(): NavHostController = rememberNavController()

@Composable
fun V2NavHost(
    navController: NavHostController,
    startDestination: V2TemplateDestination = V2TemplateDestination(),
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable<V2TemplateDestination> { backStackEntry ->
            V2TemplateRoute(
                navController = navController,
                initialDestination = backStackEntry.toRoute<V2TemplateDestination>(),
            )
        }
    }
}
