package com.example.memory

import android.content.Context
import com.example.security.KeystoreCryptoManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object MemoryModule {

    @Provides
    @Singleton
    fun provideMyraMemoryDatabase(
        @ApplicationContext context: Context
    ): MyraMemoryDatabase = MyraMemoryDatabase.build(context)

    @Provides
    @Singleton
    fun provideMemoryDao(db: MyraMemoryDatabase): MemoryDao = db.memoryDao()

    @Provides
    @Singleton
    fun provideMemoryCipher(
        @ApplicationContext context: Context,
        keystoreCryptoManager: KeystoreCryptoManager
    ): MemoryCipher = AndroidKeystoreMemoryCipher(context, keystoreCryptoManager)

    @Provides
    @Singleton
    fun provideMemoryManager(
        dao: MemoryDao,
        cipher: MemoryCipher
    ): MemoryManager = MemoryManager(dao, cipher)
}
