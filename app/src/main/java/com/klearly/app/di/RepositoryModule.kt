package com.klearly.app.di

import com.klearly.app.data.repository.OfflineFirstProductRepository
import com.klearly.app.domain.repository.ProductRepository
import org.koin.dsl.module
import kotlin.time.Clock

val repositoryModule = module {
    single<Clock> { Clock.System }
    single<ProductRepository> {
        OfflineFirstProductRepository(api = get(), dao = get(), clock = get())
    }
}
