package com.klearly.app.presentation.productlist

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.klearly.app.R
import com.klearly.app.domain.model.Product
import com.klearly.app.presentation.common.DeleteConfirmationDialog
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Composable
fun ProductListRoute(
    onAddProductClick: () -> Unit,
    onProductClick: (String) -> Unit,
    viewModel: ProductListViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ProductListScreen(
        state = state,
        onRefresh = viewModel::onRefresh,
        onRetry = viewModel::onRetry,
        onErrorShown = viewModel::onErrorShown,
        onFavoriteClick = viewModel::onFavoriteClick,
        onAddProductClick = onAddProductClick,
        onProductClick = onProductClick,
        onDeleteRequest = viewModel::onDeleteRequest,
        onDeleteConfirm = viewModel::onDeleteConfirm,
        onDeleteDismiss = viewModel::onDeleteDismiss,
    )
}

/** What the screen body shows for a given state. */
internal enum class ProductListContent { Loading, FullScreenError, Empty, List }

/**
 * A loader while nothing is stored and a load runs, a full-screen error with
 * Retry while nothing is stored and the last load failed, an empty state with
 * Refresh while nothing is stored and nothing failed, otherwise the list.
 */
internal fun ProductListUiState.content(): ProductListContent = when {
    products.isEmpty() && (isLoading || isRefreshing) -> ProductListContent.Loading
    products.isEmpty() && errorMessage != null -> ProductListContent.FullScreenError
    products.isEmpty() -> ProductListContent.Empty
    else -> ProductListContent.List
}

/**
 * The snackbar is only used when products are stored. With nothing stored the
 * error shows full screen and must not be cleared, or the Retry screen would go.
 */
internal fun ProductListUiState.snackbarMessage(): Int? =
    errorMessage.takeIf { products.isNotEmpty() }

/** The product's name, or [unnamed] when the name is missing or blank. */
internal fun displayName(name: String, unnamed: String): String = name.ifBlank { unnamed }

/** The price in [locale] with 2 decimals and no currency symbol. */
internal fun formatPrice(price: BigDecimal, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
        roundingMode = RoundingMode.HALF_UP
    }.format(price)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductListScreen(
    state: ProductListUiState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onErrorShown: () -> Unit,
    onFavoriteClick: (String) -> Unit,
    onAddProductClick: () -> Unit,
    onProductClick: (String) -> Unit,
    onDeleteRequest: (Product) -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarRes = state.snackbarMessage()
    val snackbarText = snackbarRes?.let { stringResource(it) }
    val currentOnErrorShown by rememberUpdatedState(onErrorShown)

    LaunchedEffect(snackbarRes, snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            currentOnErrorShown()
        }
    }

    val pendingDelete = state.pendingDeleteProduct
    if (pendingDelete != null) {
        DeleteConfirmationDialog(
            productName = displayName(pendingDelete.name, stringResource(R.string.product_list_unnamed)),
            isDeleting = state.isDeleting,
            onConfirm = onDeleteConfirm,
            onDismiss = onDeleteDismiss,
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.product_list_title)) }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // Shown in every content state, at the bottom end.
        floatingActionButton = {
            FloatingActionButton(onClick = onAddProductClick) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = stringResource(R.string.product_list_add_cd),
                )
            }
        },
    ) { innerPadding ->
        val bodyModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
        when (state.content()) {
            ProductListContent.Loading -> LoadingContent(bodyModifier)
            ProductListContent.FullScreenError -> FullScreenError(
                // content() only returns FullScreenError when errorMessage is set.
                messageRes = checkNotNull(state.errorMessage),
                onRetry = onRetry,
                modifier = bodyModifier,
            )
            ProductListContent.Empty -> PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = onRefresh,
                modifier = bodyModifier,
            ) {
                EmptyContent(onRefresh = onRefresh)
            }
            ProductListContent.List -> PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = onRefresh,
                modifier = bodyModifier,
            ) {
                ProductList(
                    products = state.products,
                    lastUpdated = state.lastUpdated,
                    onFavoriteClick = onFavoriteClick,
                    onProductClick = onProductClick,
                    onDeleteRequest = onDeleteRequest,
                )
            }
        }
    }
}

@Composable
private fun LoadingContent(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.product_list_loading_cd)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            modifier = Modifier.semantics { contentDescription = description },
        )
    }
}

@Composable
private fun FullScreenError(
    @StringRes messageRes: Int,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(messageRes),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text(stringResource(R.string.common_retry))
        }
    }
}

@Composable
private fun EmptyContent(
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // A scrollable container, so the pull-to-refresh gesture reaches the PullToRefreshBox.
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item(key = "empty") {
            Column(
                modifier = Modifier
                    .fillParentMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.product_list_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onRefresh) {
                    Text(stringResource(R.string.common_refresh))
                }
            }
        }
    }
}

@Composable
private fun ProductList(
    products: List<Product>,
    lastUpdated: Instant?,
    onFavoriteClick: (String) -> Unit,
    onProductClick: (String) -> Unit,
    onDeleteRequest: (Product) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Keyed by id with animateItem(), so a starred product visibly moves. The
    // list keeps its scroll position; it never scrolls to the moved row.
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        // Room for the FAB (56 dp + 16 dp margin + 16 dp), so the last row can scroll clear of it.
        contentPadding = PaddingValues(bottom = FabClearance),
    ) {
        if (lastUpdated != null) {
            item(key = "last_updated") {
                LastUpdated(lastUpdated)
            }
        }
        items(products, key = { it.id }) { product ->
            Column(Modifier.animateItem()) {
                ProductRow(
                    product,
                    onFavoriteClick = onFavoriteClick,
                    onProductClick = onProductClick,
                    onDeleteRequest = onDeleteRequest,
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun LastUpdated(lastUpdated: Instant, modifier: Modifier = Modifier) {
    val relative = DateUtils.getRelativeTimeSpanString(
        lastUpdated.toEpochMilliseconds(),
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()
    Text(
        text = stringResource(R.string.product_list_last_updated, relative),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ProductRow(
    product: Product,
    onFavoriteClick: (String) -> Unit,
    onProductClick: (String) -> Unit,
    onDeleteRequest: (Product) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val name = displayName(product.name, stringResource(R.string.product_list_unnamed))
    val price = product.price?.let { formatPrice(it, locale) }
        ?: stringResource(R.string.product_list_price_missing)
    val deleteActionLabel = stringResource(R.string.product_list_delete_action)
    val coroutineScope = rememberCoroutineScope()
    val dismissState = rememberSwipeToDismissBoxState()

    // Swiping reveals the delete icon in the background; it always snaps back
    // afterwards, so swiping alone never deletes anything. Only tapping the
    // revealed icon requests delete. TalkBack users get the same action
    // through a custom accessibility action on the row, since the gesture
    // isn't discoverable without sight.
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer),
                contentAlignment = Alignment.CenterEnd,
            ) {
                IconButton(
                    onClick = {
                        onDeleteRequest(product)
                        coroutineScope.launch { dismissState.reset() }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = deleteActionLabel,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        },
        onDismiss = { coroutineScope.launch { dismissState.reset() } },
    ) {
        // The star is its own clickable, so its taps never reach the row, and
        // TalkBack keeps it as a separate item.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .clickable(
                    onClickLabel = stringResource(R.string.product_list_edit_action),
                    onClick = { onProductClick(product.id) },
                )
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(
                            label = deleteActionLabel,
                            action = { onDeleteRequest(product); true },
                        ),
                    )
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = price,
                style = MaterialTheme.typography.bodyLarge,
                color = if (product.price == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            // IconToggleButton gives toggle semantics (on/off for TalkBack) and a 48 dp touch target.
            IconToggleButton(
                checked = product.isFavorite,
                onCheckedChange = { onFavoriteClick(product.id) },
            ) {
                Icon(
                    painter = painterResource(
                        if (product.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border,
                    ),
                    contentDescription = stringResource(R.string.product_list_favorite_cd, name),
                    tint = if (product.isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

private val FabClearance = 88.dp

private val previewProducts = listOf(
    Product(id = "4", name = "Apple iPhone 11, 64GB", price = BigDecimal("389.99"), isFavorite = true),
    Product(id = "1", name = "Google Pixel 6 Pro", price = null),
    Product(id = "12", name = "Apple iPad Air", price = BigDecimal("419.99")),
    Product(id = "99", name = "", price = BigDecimal("1849.99")),
)

@Preview(showBackground = true)
@Composable
private fun ProductListContentPreview() {
    MaterialTheme {
        ProductListScreen(
            state = ProductListUiState(
                products = previewProducts,
                isLoading = false,
                lastUpdated = Clock.System.now() - 5.minutes,
            ),
            onRefresh = {},
            onRetry = {},
            onErrorShown = {},
            onFavoriteClick = {},
            onAddProductClick = {},
            onProductClick = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductListLoadingPreview() {
    MaterialTheme {
        ProductListScreen(
            state = ProductListUiState(isLoading = true),
            onRefresh = {},
            onRetry = {},
            onErrorShown = {},
            onFavoriteClick = {},
            onAddProductClick = {},
            onProductClick = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductListEmptyWithErrorPreview() {
    MaterialTheme {
        ProductListScreen(
            state = ProductListUiState(
                isLoading = false,
                errorMessage = R.string.error_network,
            ),
            onRefresh = {},
            onRetry = {},
            onErrorShown = {},
            onFavoriteClick = {},
            onAddProductClick = {},
            onProductClick = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductListRefreshingPreview() {
    MaterialTheme {
        ProductListScreen(
            state = ProductListUiState(
                products = previewProducts,
                isLoading = false,
                isRefreshing = true,
                lastUpdated = Clock.System.now() - 2.hours,
            ),
            onRefresh = {},
            onRetry = {},
            onErrorShown = {},
            onFavoriteClick = {},
            onAddProductClick = {},
            onProductClick = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductListDeleteConfirmationPreview() {
    MaterialTheme {
        ProductListScreen(
            state = ProductListUiState(
                products = previewProducts,
                isLoading = false,
                lastUpdated = Clock.System.now() - 5.minutes,
                pendingDeleteProduct = previewProducts.first(),
            ),
            onRefresh = {},
            onRetry = {},
            onErrorShown = {},
            onFavoriteClick = {},
            onAddProductClick = {},
            onProductClick = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductListEmptyPreview() {
    MaterialTheme {
        ProductListScreen(
            state = ProductListUiState(isLoading = false),
            onRefresh = {},
            onRetry = {},
            onErrorShown = {},
            onFavoriteClick = {},
            onAddProductClick = {},
            onProductClick = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}
