package com.klearly.app.di

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.module
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class KoinModulesTest {

    @Test
    fun `app modules resolve every dependency`() {
        module {
            includes(appModules)
        }.verify(
            extraTypes = listOf(
                Context::class,
                SavedStateHandle::class,
            )
        )
    }
}
