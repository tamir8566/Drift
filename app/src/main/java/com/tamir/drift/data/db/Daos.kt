package com.tamir.drift.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY isUnparsed DESC, timestamp DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    suspend fun getAll(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE timestamp >= :from AND timestamp < :to")
    suspend fun getBetween(from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observeById(id: Long): Flow<TransactionEntity?>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    /**
     * Captured rows with this amount whose transaction time or creation time falls in the range.
     * The creation time is when the text was captured; the transaction time may have been moved
     * to another day by a date written in the text, so both are looked at.
     */
    @Query(
        "SELECT * FROM transactions WHERE source != 'MANUAL' AND isUnparsed = 0 AND amountFull = :amountFull " +
            "AND ((timestamp BETWEEN :from AND :to) OR (createdAt BETWEEN :from AND :to))",
    )
    suspend fun findSameAmountAround(amountFull: Long, from: Long, to: Long): List<TransactionEntity>

    /** An unparsed row holding exactly this captured text, created at or after [since] (a re-posted notification). */
    @Query("SELECT * FROM transactions WHERE isUnparsed = 1 AND rawText = :rawText AND createdAt >= :since LIMIT 1")
    suspend fun findUnparsedWithText(rawText: String, since: Long): TransactionEntity?

    @Insert
    suspend fun insert(t: TransactionEntity): Long

    /** Writes the row under its own id — used to bring back a row that was just deleted (undo). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(t: TransactionEntity): Long

    @Update
    suspend fun update(t: TransactionEntity)

    /** Sets the category of the given rows (pass at most a few hundred ids per call). */
    /** Moves every expense of one category to another; returns how many rows changed. */
    @Query("UPDATE transactions SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveCategory(from: String, to: String): Int

    @Query("UPDATE transactions SET categoryId = :categoryId WHERE id IN (:ids)")
    suspend fun setCategory(ids: List<Long>, categoryId: String)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface RawCaptureDao {
    @Query("SELECT * FROM raw_captures ORDER BY capturedAt DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<RawCaptureEntity>>

    @Query("SELECT * FROM raw_captures WHERE id = :id")
    suspend fun getById(id: Long): RawCaptureEntity?

    /** Capture times of the newest [limit] rows (for the capture watchdog). */
    @Query("SELECT capturedAt FROM raw_captures ORDER BY capturedAt DESC LIMIT :limit")
    suspend fun latestTimes(limit: Int): List<Long>

    @Insert
    suspend fun insert(r: RawCaptureEntity): Long

    @Update
    suspend fun update(r: RawCaptureEntity)

    /** Keeps only the newest [keep] rows (PRD: last 20). */
    @Query(
        "DELETE FROM raw_captures WHERE id NOT IN (SELECT id FROM raw_captures ORDER BY capturedAt DESC LIMIT :keep)",
    )
    suspend fun prune(keep: Int)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder")
    suspend fun getAll(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: String): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(list: List<CategoryEntity>)

    @Query("UPDATE categories SET monthlyBudget = :budget WHERE id = :id")
    suspend fun setBudget(id: String, budget: Long?)

    @Insert
    suspend fun insert(c: CategoryEntity)

    @Query("UPDATE categories SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("UPDATE categories SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: String, order: Int)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface MerchantRuleDao {
    @Query("SELECT * FROM merchant_rules")
    fun observeAll(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules")
    suspend fun getAll(): List<MerchantRuleEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(list: List<MerchantRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: MerchantRuleEntity)

    @Query("DELETE FROM merchant_rules WHERE keyword = :keyword")
    suspend fun delete(keyword: String)

    @Query("DELETE FROM merchant_rules WHERE categoryId = :categoryId")
    suspend fun deleteForCategory(categoryId: String)
}

@Dao
interface ParsePatternDao {
    @Query("SELECT * FROM parse_patterns ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ParsePatternEntity>>

    @Query("SELECT * FROM parse_patterns ORDER BY createdAt DESC")
    suspend fun getAll(): List<ParsePatternEntity>

    @Insert
    suspend fun insert(p: ParsePatternEntity): Long

    /** Writes a pattern back under its id (the undo of a delete). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(p: ParsePatternEntity): Long

    @Query("DELETE FROM parse_patterns WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets ORDER BY month")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets ORDER BY month")
    suspend fun getAll(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(b: BudgetEntity)
}

@Dao
interface SavingsDao {
    @Query("SELECT * FROM savings_goals ORDER BY targetDate")
    fun observeGoals(): Flow<List<SavingsGoalEntity>>

    @Query("SELECT * FROM savings_deposits ORDER BY timestamp DESC")
    fun observeDeposits(): Flow<List<SavingsDepositEntity>>

    @Insert
    suspend fun insertGoal(g: SavingsGoalEntity): Long

    /** Write a goal and its deposits back under their ids (the undo of a delete). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(g: SavingsGoalEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeposits(list: List<SavingsDepositEntity>)

    @Update
    suspend fun updateGoal(g: SavingsGoalEntity)

    @Query("DELETE FROM savings_goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    @Query("DELETE FROM savings_deposits WHERE goalId = :goalId")
    suspend fun deleteDepositsOf(goalId: Long)

    @Insert
    suspend fun insertDeposit(d: SavingsDepositEntity): Long
}

@Dao
interface JobDao {
    @Query("SELECT * FROM jobs ORDER BY isActive DESC, createdAt")
    fun observeAll(): Flow<List<JobEntity>>

    @Query("SELECT * FROM jobs ORDER BY isActive DESC, createdAt")
    suspend fun getAll(): List<JobEntity>

    @Query("SELECT * FROM jobs WHERE id = :id")
    suspend fun getById(id: Long): JobEntity?

    @Query("SELECT COUNT(*) FROM jobs")
    suspend fun count(): Int

    @Insert
    suspend fun insert(j: JobEntity): Long

    @Update
    suspend fun update(j: JobEntity)

    @Query("UPDATE jobs SET isActive = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    /** Marks one job as the main one and clears the mark on every other job (exactly one main). */
    @Query("UPDATE jobs SET isMain = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setMain(id: Long)

    /** Removes the main mark from every job; the automatic choice applies again. */
    @Query("UPDATE jobs SET isMain = 0")
    suspend fun clearMain()
}

@Dao
interface ShiftDao {
    @Query("SELECT * FROM shifts ORDER BY date DESC, createdAt DESC")
    fun observeAll(): Flow<List<ShiftEntity>>

    @Query("SELECT * FROM shifts ORDER BY date DESC, createdAt DESC")
    suspend fun getAll(): List<ShiftEntity>

    @Query("SELECT * FROM shifts WHERE id = :id")
    suspend fun getById(id: Long): ShiftEntity?

    @Insert
    suspend fun insert(s: ShiftEntity): Long

    /** Writes the row under its own id — used to bring back a deleted or overwritten shift (undo). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(s: ShiftEntity): Long

    @Update
    suspend fun update(s: ShiftEntity)

    @Query("DELETE FROM shifts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PlannedDayDao {
    @Query("SELECT * FROM planned_days ORDER BY date")
    fun observeAll(): Flow<List<PlannedDayEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(p: PlannedDayEntity)

    @Query("DELETE FROM planned_days WHERE date = :date")
    suspend fun delete(date: Long)

    @Query("SELECT COUNT(*) FROM planned_days WHERE date = :date")
    suspend fun countAt(date: Long): Int
}

@Dao
interface AlertSentDao {
    @Query("SELECT `key` FROM alerts_sent WHERE `key` LIKE :monthPrefix || '%'")
    suspend fun keysForMonth(monthPrefix: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(a: AlertSentEntity)

    @Query("DELETE FROM alerts_sent WHERE sentAt < :before")
    suspend fun pruneOlderThan(before: Long)
}
