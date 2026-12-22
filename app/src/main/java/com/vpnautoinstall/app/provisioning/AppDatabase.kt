package com.vpnautoinstall.app.provisioning

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [ProvisionJobEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun provisionJobs(): ProvisionJobDao
}
