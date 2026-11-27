package com.klearly.app.presentation.productform

import com.klearly.app.R
import org.junit.Assert.assertEquals
import org.junit.Test

class ProductFormModeTest {

    // AC-2
    @Test
    fun `Create uses the new product title`() {
        assertEquals(R.string.product_form_title_create, ProductFormMode.Create.titleRes())
    }

    // AC-3
    @Test
    fun `Edit uses the edit product title`() {
        assertEquals(R.string.product_form_title_edit, ProductFormMode.Edit("7").titleRes())
    }
}
