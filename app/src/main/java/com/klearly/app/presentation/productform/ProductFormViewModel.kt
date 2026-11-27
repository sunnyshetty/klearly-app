package com.klearly.app.presentation.productform

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.klearly.app.R
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.error.ProductError
import com.klearly.app.domain.repository.ProductRepository
import com.klearly.app.presentation.common.messageRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal

class ProductFormViewModel(
    private val mode: ProductFormMode,
    private val repository: ProductRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private companion object {
        const val KEY_NAME = "name"
        const val KEY_PRICE = "price"
        const val KEY_PREFILLED = "prefilled"
        const val KEY_NOT_FOUND = "notFound"
    }

    private data class SaveState(
        val isSaving: Boolean = false,
        val success: Boolean = false,
        @StringRes val generalError: Int? = null,
        val notFound: Boolean = false,
    )

    private val name = savedStateHandle.getStateFlow(KEY_NAME, "")
    private val price = savedStateHandle.getStateFlow(KEY_PRICE, "")
    private val isSaving = MutableStateFlow(false)
    private val success = MutableStateFlow(false)
    private val generalError = MutableStateFlow<Int?>(null)

    // Persisted in savedStateHandle, like KEY_PREFILLED: if the process is
    // killed and restored after a not-found pre-fill, KEY_PREFILLED blocks a
    // second getProduct lookup, so notFound must survive on its own or it
    // would silently reset to false and let Save fire an avoidable PUT.
    private val notFound = savedStateHandle.getStateFlow(KEY_NOT_FOUND, false)

    private val saveState = combine(
        isSaving,
        success,
        generalError,
        notFound,
    ) { isSaving, success, generalError, notFound ->
        SaveState(isSaving, success, generalError, notFound)
    }

    val uiState: StateFlow<ProductFormUiState> = combine(
        name,
        price,
        saveState,
    ) { name, price, saveState ->
        val nameError = if (name.isBlank() && name.isNotEmpty()) R.string.product_form_error_name_required else null
        val priceDecimal = price.toBigDecimalOrNull()
        val priceError = when {
            price.isEmpty() -> null
            priceDecimal == null || priceDecimal <= BigDecimal.ZERO || priceDecimal.scale() > 2 ->
                R.string.product_form_error_price_invalid
            else -> null
        }

        ProductFormUiState(
            name = name,
            price = price,
            nameError = nameError,
            priceError = priceError,
            isSaving = saveState.isSaving,
            isSaveEnabled = !saveState.notFound &&
                name.isNotBlank() &&
                priceDecimal != null &&
                priceDecimal > BigDecimal.ZERO &&
                priceDecimal.scale() <= 2 &&
                !saveState.isSaving,
            success = saveState.success,
            generalError = saveState.generalError,
            notFound = saveState.notFound,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductFormUiState())

    init {
        val editMode = mode as? ProductFormMode.Edit
        if (editMode != null && savedStateHandle.get<Boolean>(KEY_PREFILLED) != true) {
            viewModelScope.launch {
                val product = repository.getProduct(editMode.productId)
                if (product == null) {
                    savedStateHandle[KEY_NOT_FOUND] = true
                    generalError.value = ProductError.NotFound.messageRes()
                } else {
                    // Assumes getProduct resolves before the user can start
                    // typing: it's a one-shot read of an already-warm Room
                    // Flow, not a network hop, so a pre-fill slow enough to
                    // clobber a fast edit is a known, accepted, negligible risk.
                    savedStateHandle[KEY_NAME] = product.name
                    savedStateHandle[KEY_PRICE] = product.price?.setScale(2)?.toPlainString() ?: ""
                }
                savedStateHandle[KEY_PREFILLED] = true
            }
        }
    }

    fun onNameChange(newName: String) {
        savedStateHandle[KEY_NAME] = newName
    }

    fun onPriceChange(newPrice: String) {
        savedStateHandle[KEY_PRICE] = newPrice
    }

    fun onSave() {
        val currentState = uiState.value
        if (!currentState.isSaveEnabled) return

        isSaving.value = true
        generalError.value = null

        viewModelScope.launch {
            val price = currentState.price.toBigDecimal()
            val result = when (mode) {
                ProductFormMode.Create -> repository.createProduct(currentState.name, price)
                is ProductFormMode.Edit -> repository.updateProduct(mode.productId, currentState.name, price)
            }
            when (result) {
                is DataResult.Success -> {
                    isSaving.value = false
                    success.value = true
                }
                is DataResult.Failure -> {
                    isSaving.value = false
                    generalError.value = result.error.messageRes()
                }
            }
        }
    }
}
