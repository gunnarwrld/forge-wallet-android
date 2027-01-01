package dev.ledgerforge.wallet.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Dao
interface PendingSetupDao {
    @Query("SELECT * FROM pending_setup WHERE id = 1")
    suspend fun get(): PendingSetupEntity?

    @Upsert
    suspend fun upsert(row: PendingSetupEntity)

    @Upsert
    suspend fun upsertAccount(account: AccountEntity)

    @Query("DELETE FROM pending_setup")
    suspend fun clear()

    /**
     * Stores Alice and Bob together and drops the setup keys. A crash between the two
     * inserts would otherwise leave one wallet on the device and a retry would look like
     * a second pair.
     */
    @Transaction
    suspend fun storeDemoWallets(
        alice: AccountEntity,
        bob: AccountEntity,
    ) {
        upsertAccount(alice)
        upsertAccount(bob)
        clear()
    }
}
