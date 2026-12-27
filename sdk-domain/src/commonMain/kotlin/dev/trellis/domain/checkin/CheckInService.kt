package dev.trellis.domain.checkin

import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreePlanId
import kotlinx.serialization.Serializable

@Serializable
enum class CheckInMode { DAILY, CONTINUOUS }

@Serializable
data class CheckInLink(val plan: TreePlanId, val node: PlanNodeRef)

@Serializable
enum class Transition { ARCHIVE, REOPEN, INTERRUPT, RESTART }

/** Dates are local YYYY-MM-DD. ISO weekday 1 = Monday. Card IDs are independent of plan IDs. */
@Serializable
sealed interface CheckInCommand {
    @Serializable
    data class Create(
        val name: String,
        val start: String,
        val mode: CheckInMode = CheckInMode.DAILY,
        val weekdays: Set<Int> = (1..7).toSet(),
        val icon: String = "book",
        val color: String = "mint",
        val description: String = "",
        val links: Set<CheckInLink> = emptySet(),
    ) : CheckInCommand

    @Serializable
    data class Edit(
        val name: String? = null,
        val icon: String? = null,
        val color: String? = null,
        val description: String? = null,
    ) : CheckInCommand

    @Serializable data class ChangeMode(val mode: CheckInMode) : CheckInCommand
    @Serializable data class Schedule(val weekdays: Set<Int>) : CheckInCommand
    @Serializable data class Confirm(val date: String, val backfill: Boolean = false, val source: CheckInLink? = null) : CheckInCommand
    /** Only withdraw the confirmations actually observed by this user. */
    @Serializable data class Undo(val date: String, val observed: Set<String>) : CheckInCommand
    @Serializable data class Lifecycle(val action: Transition) : CheckInCommand
    @Serializable data class Link(val target: CheckInLink, val enabled: Boolean) : CheckInCommand
    @Serializable data class Move(val beforeId: String?) : CheckInCommand
}

/** Use a fresh UUID per operation. Lifecycle and mode changes require the displayed card version. */
@Serializable
data class CheckInRequest(
    val requestId: String,
    val cardId: String,
    val command: CheckInCommand,
    val expectedDate: String,
    val expectedVersion: String? = null,
)

enum class CheckInResult { SAVED, ALREADY_CONFIRMED, REJECTED, STALE, STORAGE_ERROR }
enum class DayState { OUTSIDE, FUTURE, REST, PENDING, MISSED, DONE, INTERRUPTED }

data class CheckInDay(
    val date: String,
    val state: DayState,
    val level: Int = 0,
    val backfilled: Boolean = false,
    val confirmationIds: Set<String> = emptySet(),
)

data class CheckInCard(
    val id: String,
    val version: String,
    val settings: CheckInCommand.Create,
    val archived: Boolean,
    val interrupted: Boolean,
    val canChangeMode: Boolean,
    val periodStart: String,
    val streak: Int,
    val total: Int,
    val longest: Int,
    val monthTotal: Int,
    val today: CheckInDay,
    val heatmap: List<CheckInDay>,
    val nextWeekdays: Set<Int>,
)

interface CheckInService {
    suspend fun submit(request: CheckInRequest): CheckInResult
    suspend fun cards(archived: Boolean = false, linkedTo: CheckInLink? = null): List<CheckInCard>
    suspend fun month(cardId: String, yearMonth: String): List<CheckInDay>
}
