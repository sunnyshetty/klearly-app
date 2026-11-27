package com.klearly.app.di

import androidx.room.Room
import com.klearly.app.data.local.CatalogDao
import com.klearly.app.data.local.KlearlyDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

private const val DATABASE_NAME = "klearly.db"

val databaseModule = module {
    single {
        // No destructive migration fallback: it would wipe user-created products.
        Room.databaseBuilder(androidContext(), KlearlyDatabase::class.java, DATABASE_NAME).build()
    }
    single<CatalogDao> { get<KlearlyDatabase>().catalogDao() }
}
