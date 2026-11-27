package com.klearly.app.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.klearly.app.presentation.productform.ProductFormScreen
import com.klearly.app.presentation.productlist.ProductListRoute

/**
 * The app's screens on a saved Navigation 3 back stack, with the list as the
 * root. Each entry gets its own saved state and ViewModelStore, so the list's
 * ViewModel and scroll position are kept while the form is on top.
 */
@Composable
fun KlearlyNavDisplay(modifier: Modifier = Modifier) {
    val backStack = rememberNavBackStack(ProductListKey)
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.navigateBack() },
        // Saveable state first, then the ViewModel store, as Navigation 3 requires.
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<ProductListKey> {
                ProductListRoute(
                    onAddProductClick = { backStack.openProductForm(null) },
                    onProductClick = { id -> backStack.openProductForm(id) },
                )
            }
            entry<ProductFormKey> { key ->
                ProductFormScreen(mode = key.toMode(), onBack = { backStack.navigateBack() })
            }
        },
        modifier = modifier,
    )
}
