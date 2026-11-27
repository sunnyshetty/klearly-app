package com.klearly.app.presentation.navigation

import androidx.navigation3.runtime.NavKey
import com.klearly.app.presentation.productform.ProductFormMode
import org.junit.Assert.assertEquals
import org.junit.Test

class BackStackTest {

    private val backStack = mutableListOf<NavKey>(ProductListKey)

    // AC-2
    @Test
    fun `openProductForm without an id opens the form in create mode`() {
        backStack.openProductForm(null)

        assertEquals(listOf(ProductListKey, ProductFormKey(null)), backStack)
        assertEquals(ProductFormMode.Create, (backStack.last() as ProductFormKey).toMode())
    }

    // AC-3
    @Test
    fun `openProductForm with an id opens the form in edit mode for that id`() {
        backStack.openProductForm("7")

        assertEquals(ProductFormKey("7"), backStack.last())
        assertEquals(ProductFormMode.Edit("7"), (backStack.last() as ProductFormKey).toMode())
    }

    // AC-6
    @Test
    fun `openProductForm twice with the same id keeps one form`() {
        backStack.openProductForm("7")
        backStack.openProductForm("7")

        assertEquals(listOf(ProductListKey, ProductFormKey("7")), backStack)
    }

    // AC-6
    @Test
    fun `openProductForm twice with different ids keeps the first form`() {
        backStack.openProductForm(null)
        backStack.openProductForm("7")

        assertEquals(listOf(ProductListKey, ProductFormKey(null)), backStack)
    }

    // AC-5
    @Test
    fun `navigateBack from the form returns to the list`() {
        backStack.openProductForm("7")

        backStack.navigateBack()

        assertEquals(listOf<NavKey>(ProductListKey), backStack)
    }

    // AC-6
    @Test
    fun `navigateBack twice from the form keeps the list`() {
        backStack.openProductForm("7")

        backStack.navigateBack()
        backStack.navigateBack()

        assertEquals(listOf<NavKey>(ProductListKey), backStack)
    }

    // AC-6
    @Test
    fun `navigateBack on the list alone keeps the list`() {
        backStack.navigateBack()

        assertEquals(listOf<NavKey>(ProductListKey), backStack)
    }

    // AC-2, AC-3
    @Test
    fun `toMode maps a null id to Create and an id to Edit`() {
        assertEquals(ProductFormMode.Create, ProductFormKey(null).toMode())
        assertEquals(ProductFormMode.Edit("7"), ProductFormKey("7").toMode())
    }
}
