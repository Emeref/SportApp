package com.example.sportapp.di

import com.example.sportapp.config.BuildConfigFeatureFlagProvider
import com.example.sportapp.config.FeatureFlagProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class FeatureFlagModule {
    @Binds
    @Singleton
    abstract fun bindFeatureFlagProvider(
        impl: BuildConfigFeatureFlagProvider
    ): FeatureFlagProvider
}
