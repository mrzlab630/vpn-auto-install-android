package com.vpnautoinstall.app.provisioning

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProvisionJobDao {
    @Insert
    suspend fun insert(job: ProvisionJobEntity)

    @Update
    suspend fun update(job: ProvisionJobEntity): Int

    @Query("SELECT * FROM provision_jobs WHERE jobId = :jobId")
    suspend fun get(jobId: String): ProvisionJobEntity?

    @Query("SELECT * FROM provision_jobs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ProvisionJobEntity>>
}
