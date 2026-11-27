package com.klearly.app.presentation.productlist

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.repository.ProductRepository
import com.klearly.app.presentation.common.messageRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Shows the stored catalog and refreshes it. The list always comes from the
 * repository's stored data; a refresh only changes what is stored.
 */
class ProductListViewModel(
    private val repository: ProductRepository,
) : ViewModel() {

    private data class RefreshState(
        val isRefreshing: Boolean = false,
        @StringRes val errorMessage: Int? = null,
    )

    private val refreshState = MutableStateFlow(RefreshState())

    val uiState: StateFlow<ProductListUiState> = combine(
        repository.observeProducts(),
        repository.observeLastUpdated(),
        refreshState,
    ) { products, lastUpdated, refresh ->
        ProductListUiState(
            products = products,
            isLoading = false,
            isRefreshing = refresh.isRefreshing,
            lastUpdated = lastUpdated,
            errorMessage = refresh.errorMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductListUiState())

    init {
        // Once per ViewModel, so a rotation (same ViewModel) makes no new request.
        launchRefresh { repository.refreshIfStale() }
    }

    fun onRefresh() = launchRefresh { repository.refresh() }

    fun onRetry() = launchRefresh { repository.refresh() }

    /**
     * Flips the favorite mark of [productId]. Local only, so it runs even while
     * a refresh is in progress and never touches the refresh or error state; the
     * new star and order arrive through `observeProducts()`.
     */
    fun onFavoriteClick(productId: String) {
        viewModelScope.launch { repository.toggleFavorite(productId) }
    }

    fun onErrorShown() {
        refreshState.update { it.copy(errorMessage = null) }
    }

    /** Starts [action] unless a refresh is already running. */
    private fun launchRefresh(action: suspend () -> DataResult<Unit>) {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true, errorMessage = null) }
        viewModelScope.launch {
            val result = action()
            refreshState.update { state ->
                when (result) {
                    is DataResult.Success -> state.copy(isRefreshing = false)
                    is DataResult.Failure -> state.copy(
                        isRefreshing = false,
                        errorMessage = result.error.messageRes(),
                    )
                }
            }
        }
    }
}
