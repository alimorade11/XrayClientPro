package com.myname.xrayclient.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** One stored server configuration (any supported protocol). No server is hardcoded;
 *  every row comes from user import (link, file, QR, clipboard or subscription). */
@Entity(tableName = "configs")
data class ConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val protocol: String,          // vless, vmess, trojan, shadowsocks, wireguard, openvpn
    val address: String,           // server host (for ping test)
    val port: Int,                 // server port (for ping test)
    val rawLink: String,           // original share link / file content
    val outboundJson: String,      // generated Xray outbound object (empty for openvpn)
    val source: String = "manual", // manual | subscription
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ConfigDao {
    @Query("SELECT * FROM configs ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<ConfigEntity>>

    @Query("SELECT * FROM configs ORDER BY createdAt ASC")
    suspend fun getAll(): List<ConfigEntity>

    @Query("SELECT * FROM configs WHERE id = :id")
    suspend fun getById(id: Long): ConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(config: ConfigEntity): Long

    @Update
    suspend fun update(config: ConfigEntity)

    @Delete
    suspend fun delete(config: ConfigEntity)

    @Query("DELETE FROM configs WHERE source = 'subscription'")
    suspend fun deleteSubscriptionConfigs()
}

@Database(entities = [ConfigEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun configDao(): ConfigDao
}
