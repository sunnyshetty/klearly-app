package com.klearly.app.presentation.productform

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.klearly.app.R
import com.klearly.app.presentation.common.DeleteConfirmationDialog
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * The entry point for the product form. Connects to [ProductFormViewModel] and
 * handles the success navigation back to the catalog.
 */
@Composable
fun ProductFormRoute(
    mode: ProductFormMode,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProductFormViewModel = koinViewModel { parametersOf(mode) },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    if (uiState.success) {
        LaunchedEffect(Unit) {
            onBack()
        }
    }

    ProductFormScreen(
        mode = mode,
        uiState = uiState,
        onNameChange = viewModel::onNameChange,
        onPriceChange = viewModel::onPriceChange,
        onSave = viewModel::onSave,
        onBack = onBack,
        onDeleteClick = viewModel::onDeleteClick,
        onDeleteConfirm = viewModel::onDeleteConfirm,
        onDeleteDismiss = viewModel::onDeleteDismiss,
        modifier = modifier,
    )
}

/**
 * The product form UI: fields for name and price, validation errors, and a
 * save button in the top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductFormScreen(
    mode: ProductFormMode,
    uiState: ProductFormUiState,
    onNameChange: (String) -> Unit,
    onPriceChange: (String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    onDeleteClick: () -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val generalError = uiState.generalError

    if (generalError != null) {
        val message = stringResource(generalError)
        LaunchedEffect(generalError) {
            snackbarHostState.showSnackbar(message)
        }
    }

    if (uiState.showDeleteConfirmation) {
        DeleteConfirmationDialog(
            productName = uiState.name,
            isDeleting = uiState.isDeleting,
            onConfirm = onDeleteConfirm,
            onDismiss = onDeleteDismiss,
        )
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(mode.titleRes())) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !uiState.isSaving && !uiState.isDeleting) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.common_navigate_up_cd),
                        )
                    }
                },
                actions = {
                    if (uiState.isSaving || uiState.isDeleting) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        // No Delete action for Create (nothing to delete yet) or
                        // for an edit whose product is already gone.
                        if (mode is ProductFormMode.Edit && !uiState.notFound) {
                            IconButton(onClick = onDeleteClick) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = stringResource(R.string.product_form_delete_cd),
                                )
                            }
                        }
                        TextButton(
                            onClick = onSave,
                            enabled = uiState.isSaveEnabled && !uiState.notFound,
                        ) {
                            Text(stringResource(R.string.product_form_save))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
        ) {
            if (uiState.isSaving) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(16.dp))
            }

            OutlinedTextField(
                value = uiState.name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.product_form_label_name)) },
                modifier = Modifier.fillMaxWidth(),
                isError = uiState.nameError != null,
                supportingText = uiState.nameError?.let { { Text(stringResource(it)) } },
                singleLine = true,
                enabled = !uiState.isSaving && !uiState.isDeleting && !uiState.notFound,
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = uiState.price,
                onValueChange = onPriceChange,
                label = { Text(stringResource(R.string.product_form_label_price)) },
                modifier = Modifier.fillMaxWidth(),
                isError = uiState.priceError != null,
                supportingText = uiState.priceError?.let { { Text(stringResource(it)) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                enabled = !uiState.isSaving && !uiState.isDeleting && !uiState.notFound,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductFormCreatePreview() {
    MaterialTheme {
        ProductFormScreen(
            mode = ProductFormMode.Create,
            uiState = ProductFormUiState(isSaveEnabled = true),
            onNameChange = {},
            onPriceChange = {},
            onSave = {},
            onBack = {},
            onDeleteClick = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductFormErrorPreview() {
    MaterialTheme {
        ProductFormScreen(
            mode = ProductFormMode.Create,
            uiState = ProductFormUiState(
                name = "",
                nameError = R.string.product_form_error_name_required,
                price = "abc",
                priceError = R.string.product_form_error_price_invalid,
            ),
            onNameChange = {},
            onPriceChange = {},
            onSave = {},
            onBack = {},
            onDeleteClick = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductFormEditPreview() {
    MaterialTheme {
        ProductFormScreen(
            mode = ProductFormMode.Edit("1"),
            uiState = ProductFormUiState(name = "Headset", price = "89.99", isSaveEnabled = true),
            onNameChange = {},
            onPriceChange = {},
            onSave = {},
            onBack = {},
            onDeleteClick = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductFormDeleteConfirmationPreview() {
    MaterialTheme {
        ProductFormScreen(
            mode = ProductFormMode.Edit("1"),
            uiState = ProductFormUiState(
                name = "Headset",
                price = "89.99",
                isSaveEnabled = true,
                showDeleteConfirmation = true,
            ),
            onNameChange = {},
            onPriceChange = {},
            onSave = {},
            onBack = {},
            onDeleteClick = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductFormNotFoundPreview() {
    MaterialTheme {
        ProductFormScreen(
            mode = ProductFormMode.Edit("1"),
            uiState = ProductFormUiState(
                notFound = true,
                generalError = R.string.error_not_found,
            ),
            onNameChange = {},
            onPriceChange = {},
            onSave = {},
            onBack = {},
            onDeleteClick = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
        )
    }
}
