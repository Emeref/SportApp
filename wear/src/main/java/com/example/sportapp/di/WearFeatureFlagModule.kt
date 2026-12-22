package com.example.sportapp.di

import com.example.sportapp.config.BuildConfigWearFeatureFlagProvider
import com.example.sportapp.config.WearFeatureFlagProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WearFeatureFlagModule {
    @Binds
    @Singleton
    abstract fun bindWearFeatureFlagProvider(
        impl: BuildConfigWearFeatureFlagProvider
    ): WearFeatureFlagProvider
}
