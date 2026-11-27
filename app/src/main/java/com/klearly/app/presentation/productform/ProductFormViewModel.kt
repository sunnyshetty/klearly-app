package com.klearly.app.presentation.productform

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.klearly.app.R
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
import java.math.BigDecimal

class ProductFormViewModel(
    private val repository: ProductRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private companion object {
        const val KEY_NAME = "name"
        const val KEY_PRICE = "price"
    }

    private val name = savedStateHandle.getStateFlow(KEY_NAME, "")
    private val price = savedStateHandle.getStateFlow(KEY_PRICE, "")
    private val isSaving = MutableStateFlow(false)
    private val success = MutableStateFlow(false)
    private val generalError = MutableStateFlow<Int?>(null)

    val uiState: StateFlow<ProductFormUiState> = combine(
        name,
        price,
        isSaving,
        success,
        generalError,
    ) { name, price, isSaving, success, generalError ->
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
            isSaving = isSaving,
            isSaveEnabled = name.isNotBlank() && priceDecimal != null && priceDecimal > BigDecimal.ZERO && priceDecimal.scale() <= 2 && !isSaving,
            success = success,
            generalError = generalError,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductFormUiState())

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
            val result = repository.createProduct(
                name = currentState.name,
                price = currentState.price.toBigDecimal()
            )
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
