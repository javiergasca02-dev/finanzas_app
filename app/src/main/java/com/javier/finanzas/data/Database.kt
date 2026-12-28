package com.javier.finanzas.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

object AssetKind {
    const val STOCK = "STOCK"
    const val FUND = "FUND"
}

object Role {
    const val HOLDING = "cartera"
    const val FAVORITE = "favorito"

    /** Búsqueda puntual: se analiza y desaparece sola a los [LOOKUP_DAYS] días. */
    const val LOOKUP = "consulta"
    const val LOOKUP_DAYS = 2
}

/**
 * Una acción o un fondo.
 * - symbol: símbolo de Yahoo para los precios (p. ej. NVDA, SAN.MC, 0P0000XXXX.F).
 * - analysisSymbol: símbolo que analiza el servidor (normalmente el mismo; para una cotización
 *   europea de una empresa americana conviene poner el de EE. UU.).
 */
@Serializable
@Entity(tableName = "assets")
data class AssetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String = AssetKind.STOCK,
    val symbol: String,
    val analysisSymbol: String? = null,
    val name: String,
    val currency: String = "EUR",
    val exchange: String? = null,
    val isin: String? = null,
    val broker: String? = null,
    val role: String = Role.HOLDING,
    val important: Boolean = false,
    val thresholdPct: Double? = null,
    val proxySymbol: String? = null,
    val proxyIndex: String? = null,
    val hedged: Boolean = false,
    val entornoJson: String? = null,
    val notes: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val backendSymbol: String get() = analysisSymbol?.takeIf { it.isNotBlank() } ?: symbol
    val isLookup: Boolean get() = role == Role.LOOKUP
    val lookupMsLeft: Long get() = createdAt + Role.LOOKUP_DAYS * 86_400_000L - System.currentTimeMillis()

    /** Consulta caducada: ya no se muestra en Inicio ni se analiza. */
    val lookupExpired: Boolean get() = isLookup && lookupMsLeft <= 0
    val isFund: Boolean get() = kind == AssetKind.FUND
}

object LotType {
    const val BUY = "BUY"
    const val SELL = "SELL"
}

/** Una compra o venta. priceEur = precio por participación pagado en euros. */
@Serializable
@Entity(tableName = "lots", indices = [Index("assetId")])
data class LotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assetId: Long,
    val type: String = LotType.BUY,
    val epochDay: Long,
    val quantity: Double,
    val priceEur: Double,
    val feesEur: Double = 0.0,
)

@Dao
interface AssetDao {
    @Query("SELECT * FROM assets ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<AssetEntity>>

    @Query("SELECT * FROM assets ORDER BY sortOrder, name")
    suspend fun all(): List<AssetEntity>

    @Query("SELECT * FROM assets WHERE id = :id")
    fun observe(id: Long): Flow<AssetEntity?>

    @Query("SELECT * FROM assets WHERE id = :id")
    suspend fun get(id: Long): AssetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(a: AssetEntity): Long

    @Update
    suspend fun update(a: AssetEntity)

    @Delete
    suspend fun delete(a: AssetEntity)

    @Query("DELETE FROM assets")
    suspend fun deleteAll()
}

@Dao
interface LotDao {
    @Query("SELECT * FROM lots ORDER BY epochDay, id")
    fun observeAll(): Flow<List<LotEntity>>

    @Query("SELECT * FROM lots ORDER BY epochDay, id")
    suspend fun all(): List<LotEntity>

    @Query("SELECT * FROM lots WHERE assetId = :assetId ORDER BY epochDay, id")
    fun observeFor(assetId: Long): Flow<List<LotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(l: LotEntity): Long

    @Delete
    suspend fun delete(l: LotEntity)

    @Query("DELETE FROM lots WHERE assetId = :assetId")
    suspend fun deleteFor(assetId: Long)

    @Query("DELETE FROM lots")
    suspend fun deleteAll()
}

@Database(entities = [AssetEntity::class, LotEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun assets(): AssetDao
    abstract fun lots(): LotDao

    companion object {
        fun create(ctx: Context): AppDatabase =
            Room.databaseBuilder(ctx, AppDatabase::class.java, "finanzas.db").build()
    }
}
