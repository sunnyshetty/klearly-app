package com.klearly.app.data.local

/** Where a stored product came from. Stored by name in Room. */
enum class ProductSource {
    /** Returned by `GET /objects`; replaced on every refresh. */
    BUILT_IN,

    /** Created by the user; kept when the catalog is refreshed. */
    USER,
}
