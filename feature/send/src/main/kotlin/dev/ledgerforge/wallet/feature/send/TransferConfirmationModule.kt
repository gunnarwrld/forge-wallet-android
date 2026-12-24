package dev.ledgerforge.wallet.feature.send

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TransferConfirmationModule {
    @Binds
    @Singleton
    abstract fun bind(impl: BiometricTransferConfirmation): TransferConfirmation
}
