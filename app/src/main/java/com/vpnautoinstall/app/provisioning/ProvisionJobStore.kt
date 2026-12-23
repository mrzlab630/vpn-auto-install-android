package com.vpnautoinstall.app.provisioning

import kotlinx.coroutines.flow.Flow

interface JobStore {
    suspend fun insert(job: ProvisionJobEntity)
    suspend fun update(job: ProvisionJobEntity)
    suspend fun get(jobId: String): ProvisionJobEntity?
    fun observeAll(): Flow<List<ProvisionJobEntity>>
}

class ProvisionJobStore(private val dao: ProvisionJobDao) : JobStore {
    override suspend fun insert(job: ProvisionJobEntity) = dao.insert(job)
    override suspend fun update(job: ProvisionJobEntity) {
        check(dao.update(job) == 1)
    }
    override suspend fun get(jobId: String) = dao.get(jobId)
    override fun observeAll() = dao.observeAll()
}
