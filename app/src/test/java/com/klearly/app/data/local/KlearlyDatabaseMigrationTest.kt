package com.klearly.app.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Builds a real version-1 database file from the committed `1.json` schema,
 * then opens it with the current [KlearlyDatabase] so Room runs the 1 → 2
 * migration and validates the result against version 2.
 */
@RunWith(RobolectricTestRunner::class)
class KlearlyDatabaseMigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var dbFile: File
    private var room: KlearlyDatabase? = null

    @Before
    fun setUp() {
        dbFile = context.getDatabasePath(DB_NAME)
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        room?.close()
        context.deleteDatabase(DB_NAME)
    }

    /** Runs the `createSql` and `setupQueries` of the committed schema [version]. */
    private fun createFromSchema(version: Int): SQLiteDatabase {
        // Unit tests run with the module directory as working directory.
        val schema = File("schemas/com.klearly.app.data.local.KlearlyDatabase/$version.json")
        check(schema.exists()) { "Run with the :app module as working directory; missing ${schema.absolutePath}" }
        val database = Json.parseToJsonElement(schema.readText()).jsonObject.getValue("database").jsonObject
        dbFile.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        database.getValue("entities").jsonArray.forEach { entity ->
            val table = entity.jsonObject.getValue("tableName").jsonPrimitive.content
            val createSql = entity.jsonObject.getValue("createSql").jsonPrimitive.content
            db.execSQL(createSql.replace("\${TABLE_NAME}", table))
        }
        database.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
        db.version = version
        return db
    }

    private fun SQLiteDatabase.insertProduct(id: String, source: String, position: Int, price: String?) {
        insertOrThrow(
            "products",
            null,
            ContentValues().apply {
                put("id", id)
                put("name", "Product $id")
                put("price", price)
                put("data_json", price?.let { """{"price":"$it"}""" })
                put("source", source)
                put("position", position)
            },
        )
    }

    private fun openCurrent(): KlearlyDatabase =
        // No destructive fallback: a missing or broken migration must fail here.
        Room.databaseBuilder(context, KlearlyDatabase::class.java, DB_NAME)
            .allowMainThreadQueries()
            .build()
            .also { room = it }

    @Test
    fun `version 1 database migrates to version 2 keeping the catalog`() = runTest {
        createFromSchema(1).apply {
            insertProduct(id = "4", source = "BUILT_IN", position = 3, price = "389.99")
            insertProduct(id = "u1", source = "USER", position = 0, price = null)
            insertOrThrow(
                "catalog_sync",
                null,
                ContentValues().apply {
                    put("id", CatalogSyncEntity.ID)
                    put("last_refreshed_at", REFRESHED_AT)
                },
            )
            close()
        }

        val db = openCurrent()
        val dao = db.catalogDao()

        dao.observeProducts().test {
            assertEquals(
                listOf(
                    ProductWithFavorite(
                        ProductEntity("4", "Product 4", "389.99", """{"price":"389.99"}""", ProductSource.BUILT_IN, 3),
                        isFavorite = false,
                    ),
                    ProductWithFavorite(
                        ProductEntity("u1", "Product u1", null, null, ProductSource.USER, 0),
                        isFavorite = false,
                    ),
                ),
                awaitItem(),
            )
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(REFRESHED_AT, dao.getLastRefreshedAt())

        val sqlite = db.openHelper.readableDatabase
        assertEquals(2, sqlite.version)
        sqlite.query("SELECT COUNT(*) FROM favorites").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        sqlite.query("PRAGMA table_info(favorites)").use { cursor ->
            val columns = buildList {
                while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
            assertEquals(listOf("product_id", "favorited_at"), columns)
        }
    }

    @Test
    fun `toggleFavorite works on the migrated database`() = runTest {
        createFromSchema(1).apply {
            insertProduct(id = "4", source = "BUILT_IN", position = 3, price = "389.99")
            insertProduct(id = "u1", source = "USER", position = 0, price = null)
            close()
        }
        val dao = openCurrent().catalogDao()

        dao.observeProducts().test {
            assertEquals(listOf("4" to false, "u1" to false), awaitItem().map { it.product.id to it.isFavorite })

            dao.toggleFavorite("u1", favoritedAt = REFRESHED_AT)
            assertEquals(listOf("u1" to true, "4" to false), awaitItem().map { it.product.id to it.isFavorite })

            dao.toggleFavorite("u1", favoritedAt = REFRESHED_AT)
            assertEquals(listOf("4" to false, "u1" to false), awaitItem().map { it.product.id to it.isFavorite })

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `migrated favorites table accepts rows`() = runTest {
        createFromSchema(1).close()

        val sqlite = openCurrent().openHelper.writableDatabase
        sqlite.execSQL("INSERT INTO favorites (product_id, favorited_at) VALUES ('4', $REFRESHED_AT)")

        sqlite.query("SELECT product_id, favorited_at FROM favorites").use { cursor ->
            cursor.moveToFirst()
            assertEquals("4", cursor.getString(0))
            assertEquals(REFRESHED_AT, cursor.getLong(1))
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
        const val REFRESHED_AT = 1_764_000_000_000L
    }
}
