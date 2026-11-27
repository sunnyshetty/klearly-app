package com.klearly.app.di

import com.klearly.app.presentation.productform.ProductFormMode
import com.klearly.app.presentation.productform.ProductFormViewModel
import com.klearly.app.presentation.productlist.ProductListViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val viewModelModule = module {
    viewModelOf(::ProductListViewModel)
    viewModel { (mode: ProductFormMode) -> ProductFormViewModel(mode, get(), get()) }
}
