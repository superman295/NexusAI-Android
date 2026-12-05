package com.nexusai.model

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.ceil
import kotlin.math.max

/** Conservative offline token estimator and request fitting helpers. Values are estimates, not provider tokenization. */
object TokenEstimator {
    const val IMAGE_TOKENS = 1_000
    private const val OMITTED_IMAGE_TEXT = "[image omitted: token budget]"

    fun textTokens(chars: Int): Int = if (chars <= 0) 0 else ceil(chars / 3.2).toInt() + 4
    fun textTokens(text: String): Int = textTokens(text.length)
    fun toolTokens(spec: ToolSpec): Int = textTokens(spec.name.length + spec.description.length + spec.parameters.toString().length)

    data class Breakdown(
        val instructions: Int,
        val conversation: Int,
        val memory: Int,
        val tools: Int,
        val images: Int,
        val reasoning: Int,
    ) {
        val inputTotal: Int get() = instructions + conversation + memory + tools + images + reasoning
    }

    fun estimate(instructions: String, input: List<InputItem>, tools: List<ToolSpec>): Breakdown {
        var conversation = 0
        var memory = 0
        var images = 0
        var reasoning = 0
        for (item in input) when (item) {
            is InputItem.UserText -> {
                conversation += textTokens(item.text)
                images += item.images.size * IMAGE_TOKENS
            }
            is InputItem.UserImage -> images += IMAGE_TOKENS
            is InputItem.AssistantText -> conversation += textTokens(item.text)
            is InputItem.DeveloperText -> memory += textTokens(item.text)
            is InputItem.FunctionCall -> conversation += textTokens(item.name.length + item.argumentsJson.length)
            is InputItem.FunctionOutput -> conversation += textTokens(item.output)
            is InputItem.Reasoning -> reasoning += textTokens(((item.raw["encrypted_content"] as? JsonPrimitive)?.content?.length ?: item.raw.toString().length))
        }
        return Breakdown(
            instructions = textTokens(instructions),
            conversation = conversation,
            memory = memory,
            tools = tools.sumOf(::toolTokens),
            images = images,
            reasoning = reasoning,
        )
    }

    data class Fitted(
        val instructions: String,
        val input: List<InputItem>,
        val tools: List<ToolSpec>,
        val before: Breakdown,
        val after: Breakdown,
        val actions: List<String>,
    )

    private fun isOmittedImagePlaceholder(item: InputItem): Boolean =
        item is InputItem.UserText && item.text == OMITTED_IMAGE_TEXT

    private fun userTurnIndices(input: List<InputItem>): List<Int> =
        input.mapIndexedNotNull { i, item -> if (item is InputItem.UserText && !isOmittedImagePlaceholder(item)) i else null }

    /**
     * Reduces a request below [maxInputTokens], preserving the newest user turn and the most relevant tools.
     * Tool order is relevance order; low-priority schemas are removed from the end, never the registry itself.
     */
    fun fit(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, maxInputTokens: Int): Fitted {
        val before = estimate(instructions, input, tools)
        if (maxInputTokens <= 0 || before.inputTotal <= maxInputTokens) {
            return Fitted(instructions, input, tools, before, before, emptyList())
        }
        val actions = ArrayList<String>()
        var fittedTools = tools
        var fittedInstructions = instructions
        fun current(inp: List<InputItem>) = estimate(fittedInstructions, inp, fittedTools)

        // Low-relevance tool schemas are the cheapest thing to remove: search_tools can rediscover them later.
        while (fittedTools.isNotEmpty() && current(input).inputTotal > maxInputTokens) {
            val removable = fittedTools.indices.lastOrNull { fittedTools[it].name != "search_tools" && fittedTools[it].name != "finish" }
            if (removable == null) break
            val removed = fittedTools[removable].name
            fittedTools = fittedTools.filterIndexed { i, _ -> i != removable }
            actions += "tool_schema_deferred:$removed"
        }

        var fittedInput = input
        var pass = 0
        while (current(fittedInput).inputTotal > maxInputTokens && pass < 5) {
            pass++
            val beforePass = fittedInput
            when (pass) {
                1 -> {
                    var outputIndex = -1
                    var keptLongOutputs = 0
                    fittedInput = fittedInput.map { item ->
                        if (item is InputItem.FunctionOutput) {
                            outputIndex++
                            val totalOutputs = fittedInput.count { it is InputItem.FunctionOutput }
                            val recent = totalOutputs - outputIndex <= 4
                            if (!recent && item.output.length > 700) {
                                keptLongOutputs++
                                item.copy(output = item.output.take(350) + "\n[…compacted for token budget]")
                            } else item
                        } else item
                    }
                    if (keptLongOutputs > 0) actions += "old_tool_outputs_compacted:$keptLongOutputs"
                }
                2 -> {
                    val reasoningPositions = fittedInput.mapIndexedNotNull { i, item -> if (item is InputItem.Reasoning) i else null }
                    val drop = reasoningPositions.dropLast(2).toSet()
                    if (drop.isNotEmpty()) {
                        fittedInput = fittedInput.filterIndexed { i, _ -> i !in drop }
                        actions += "old_reasoning_dropped:${drop.size}"
                    }
                }
                3 -> {
                    var removedImages = 0
                    fittedInput = fittedInput.map { item ->
                        when {
                            item is InputItem.UserText && item.images.isNotEmpty() -> {
                                removedImages += item.images.size
                                item.copy(images = emptyList(), text = (item.text + "\n" + OMITTED_IMAGE_TEXT).trim())
                            }
                            item is InputItem.UserImage -> {
                                removedImages++
                                InputItem.UserText(OMITTED_IMAGE_TEXT)
                            }
                            else -> item
                        }
                    }
                    if (removedImages > 0) actions += "images_omitted:$removedImages"
                }
                4 -> {
                    // Drop one complete oldest user turn, keeping call/output pairs together.
                    val users = userTurnIndices(fittedInput)
                    if (users.size > 1) {
                        fittedInput = fittedInput.drop(users[1])
                        actions += "oldest_turn_dropped:1"
                    }
                }
                else -> {
                    var compacted = 0
                    fittedInput = fittedInput.map { item ->
                        when {
                            item is InputItem.DeveloperText && item.text.length > 600 -> {
                                compacted++
                                item.copy(text = item.text.take(400) + "\n[…memory compacted]")
                            }
                            item is InputItem.FunctionOutput && item.output.length > 500 -> {
                                compacted++
                                item.copy(output = item.output.take(280) + "\n[…compacted]")
                            }
                            else -> item
                        }
                    }
                    if (compacted > 0) actions += "hard_compact:$compacted"
                }
            }
            if (fittedInput == beforePass && pass >= 4) break
        }
        // Continue dropping oldest history until the minute-sized budget can actually be met.
        while (estimate(fittedInstructions, fittedInput, fittedTools).inputTotal > maxInputTokens) {
            val users = userTurnIndices(fittedInput)
            if (users.size <= 1) break
            fittedInput = fittedInput.drop(users[1])
            actions += "oldest_turn_dropped:extra"
        }
        // A very large current user/file prompt is compacted last among input items: preserve its beginning and end,
        // because the actual instruction is usually there, while omitting repetitive middle content.
        run {
            val currentEstimate = estimate(fittedInstructions, fittedInput, fittedTools)
            val lastUserIndex = fittedInput.indexOfLast { it is InputItem.UserText && !isOmittedImagePlaceholder(it) }
            val lastUser = fittedInput.getOrNull(lastUserIndex) as? InputItem.UserText
            if (lastUserIndex >= 0 && lastUser != null && currentEstimate.inputTotal > maxInputTokens && lastUser.text.length > 1_200) {
                val userBudgetTokens = (maxInputTokens / 4).coerceAtLeast(240)
                if (userBudgetTokens > 180) {
                    val allowedChars = (userBudgetTokens * 3.0).toInt().coerceAtLeast(540)
                    if (lastUser.text.length > allowedChars) {
                        val marker = "\n[…middle of the large current input compacted for the provider token budget; beginning and end preserved…]\n"
                        val bodyChars = (allowedChars - marker.length).coerceAtLeast(240)
                        val head = lastUser.text.take((bodyChars * 0.62).toInt())
                        val tail = lastUser.text.takeLast((bodyChars * 0.38).toInt())
                        fittedInput = fittedInput.mapIndexed { i, item ->
                            if (i == lastUserIndex) lastUser.copy(text = head + marker + tail) else item
                        }
                        actions += "current_user_input_compacted:${lastUser.text.length}"
                    }
                }
            }
        }
        // Instructions are the last component compacted: preserve the personalized beginning and the operational tail,
        // while removing the verbose middle guidance only when the provider minute budget forces it.
        var after = estimate(fittedInstructions, fittedInput, fittedTools)
        if (after.inputTotal > maxInputTokens) {
            val instructionTokens = textTokens(fittedInstructions)
            val nonInstructionTokens = after.inputTotal - instructionTokens
            val instructionBudget = maxInputTokens - nonInstructionTokens
            if (instructionBudget > 120 && instructionTokens > instructionBudget) {
                val allowedChars = (instructionBudget * 3.0).toInt().coerceAtLeast(360)
                if (fittedInstructions.length > allowedChars) {
                    val marker = "\n[…verbose operating guidance compacted for the provider token budget; preserve safety, confirmation, honesty and verification rules…]\n"
                    val bodyChars = (allowedChars - marker.length).coerceAtLeast(120)
                    val headChars = (bodyChars * 0.62).toInt()
                    val tailChars = (bodyChars * 0.38).toInt()
                    fittedInstructions = fittedInstructions.take(headChars) + marker + fittedInstructions.takeLast(tailChars)
                    actions += "instructions_compacted:${fittedInstructions.length}"
                    after = estimate(fittedInstructions, fittedInput, fittedTools)
                }
            }
        }
        return Fitted(fittedInstructions, fittedInput, fittedTools, before, after, actions.distinct())
    }
}

/** Provider/model rate limits. Zero means unlimited/unconfigured. */
data class RateLimits(
    val inputTokensPerMinute: Int = 0,
    val totalTokensPerMinute: Int = 0,
    val requestsPerMinute: Int = 0,
    val requestsPerDay: Int = 0,
) {
    val configured: Boolean get() = inputTokensPerMinute > 0 || totalTokensPerMinute > 0 || requestsPerMinute > 0 || requestsPerDay > 0
}

data class TokenPanelState(
    val key: String = "",
    val breakdown: TokenEstimator.Breakdown = TokenEstimator.Breakdown(0, 0, 0, 0, 0, 0),
    val fitted: TokenEstimator.Breakdown = TokenEstimator.Breakdown(0, 0, 0, 0, 0, 0),
    val actions: List<String> = emptyList(),
    val minuteInput: Int = 0,
    val minuteTotal: Int = 0,
    val minuteRequests: Int = 0,
    val dayRequests: Int = 0,
    val limits: RateLimits = RateLimits(),
    val updatedAtMs: Long = 0L,
)

/** Process-wide shared request queue/rate accountant used by the main agent, helper and every specialist. */
object TokenBudgetManager {
    private data class Reservation(
        val atMs: Long,
        var inputTokens: Int,
        var outputTokens: Int,
        var finished: Boolean = false,
    )

    private val mutex = Mutex()
    private val reservations = HashMap<String, ArrayList<Reservation>>()
    private val _panel = MutableStateFlow(TokenPanelState())
    val panel: StateFlow<TokenPanelState> = _panel.asStateFlow()

    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE
    private const val RESERVED_OUTPUT = 512

    @Volatile internal var nowMs: () -> Long = System::currentTimeMillis
    @Volatile internal var sleepMs: suspend (Long) -> Unit = { delay(it) }

    suspend fun wrap(key: String, limits: RateLimits, delegate: ModelClient, contextWindowTokens: Int = 0, outputReservationTokens: Int = RESERVED_OUTPUT): ModelClient =
        if (!limits.configured && contextWindowTokens <= 0) delegate else BudgetedModelClient(key, limits, delegate, contextWindowTokens, outputReservationTokens.coerceAtLeast(RESERVED_OUTPUT))

    private class BudgetedModelClient(
        private val key: String,
        private val limits: RateLimits,
        private val delegate: ModelClient,
        private val contextWindowTokens: Int = 0,
        private val outputReservation: Int = RESERVED_OUTPUT,
    ) : ModelClient {
        override suspend fun next(
            instructions: String,
            input: List<InputItem>,
            tools: List<ToolSpec>,
            onTextDelta: (String) -> Unit,
        ): ModelTurn = next(instructions, input, tools, onTextDelta) {}

        override suspend fun next(
            instructions: String,
            input: List<InputItem>,
            tools: List<ToolSpec>,
            onTextDelta: (String) -> Unit,
            onSearch: (WebSearchCall) -> Unit,
        ): ModelTurn {
            if (limits.totalTokensPerMinute in 1..outputReservation) {
                throw ModelException(
                    429,
                    "Local token budget: totalTokensPerMinute must be greater than the $outputReservation reserved output tokens or 0/unlimited; configured ${limits.totalTokensPerMinute}",
                    retryable = false,
                    code = "local_invalid_token_budget",
                )
            }
            val totalInputCap = limits.totalTokensPerMinute.takeIf { it > outputReservation }?.minus(outputReservation) ?: 0
            // Provider context windows are not minute quotas, but they are a hard per-request input ceiling.
            // Reserve output space conservatively because providers count input+output differently.
            val contextInputCap = contextWindowTokens.takeIf { it > outputReservation * 2 }?.minus(outputReservation * 2) ?: 0
            val maxInput = listOf(limits.inputTokensPerMinute, totalInputCap, contextInputCap).filter { it > 0 }.minOrNull() ?: 0
            val fitted = TokenEstimator.fit(instructions, input, tools, maxInput)
            val estimate = fitted.after
            if (maxInput > 0 && estimate.inputTotal > maxInput) {
                throw ModelException(
                    429,
                    "Local token budget: estimated ${estimate.inputTotal} input tokens exceeds the configured $maxInput input-token window after compaction; start a new chat or raise the provider/model budget",
                    retryable = false,
                    code = "local_input_token_budget",
                )
            }
            val permit = acquire(key, limits, estimate.inputTotal, outputReservation)
            updatePanel(key, fitted, limits)
            var completed = false
            return try {
                val turn = delegate.next(fitted.instructions, fitted.input, fitted.tools, onTextDelta, onSearch)
                permit.finish(turn.usage)
                updatePanel(key, fitted, limits)
                completed = true
                turn
            } finally {
                if (!completed) permit.finish(null)
            }
        }
    }

    private class Permit(
        private val key: String,
        private val reservation: Reservation,
    ) {
        suspend fun finish(usage: Usage?) {
            TokenBudgetManager.mutex.withLock {
                if (usage != null) {
                    reservation.inputTokens = usage.inputTokens
                    reservation.outputTokens = usage.outputTokens
                }
                // Unknown usage keeps the conservative output reservation; this errs toward staying below free-tier windows.
                reservation.finished = true
            }
        }
    }

    private suspend fun acquire(key: String, limits: RateLimits, inputTokens: Int, outputReservation: Int = RESERVED_OUTPUT): Permit {
        while (true) {
            val now = nowMs()
            var waitMs = 0L
            var dailyExceeded = false
            val reservation = mutex.withLock {
                val list = reservations.getOrPut(key) { ArrayList() }
                list.removeAll { now - it.atMs > DAY }
                val minute = list.filter { now - it.atMs <= MINUTE }
                val minuteInput = minute.sumOf { it.inputTokens }
                val minuteTotal = minute.sumOf { it.inputTokens + it.outputTokens }
                val minuteRequests = minute.size
                val dayRequests = list.size
                if (limits.requestsPerDay > 0 && dayRequests + 1 > limits.requestsPerDay) {
                    dailyExceeded = true
                    null
                } else {
                    fun minuteWait(): Long {
                        val oldest = minute.minOfOrNull { it.atMs } ?: return 0L
                        return (oldest + MINUTE - now + 25L).coerceAtLeast(25L)
                    }
                    if (limits.inputTokensPerMinute > 0 && minuteInput + inputTokens > limits.inputTokensPerMinute) {
                        waitMs = minuteWait()
                        null
                    } else if (limits.totalTokensPerMinute > 0 && minuteTotal + inputTokens + outputReservation > limits.totalTokensPerMinute) {
                        waitMs = minuteWait()
                        null
                    } else if (limits.requestsPerMinute > 0 && minuteRequests + 1 > limits.requestsPerMinute) {
                        waitMs = minuteWait()
                        null
                    } else {
                        val r = Reservation(now, inputTokens, outputReservation)
                        list += r
                        r
                    }
                }
            }
            if (dailyExceeded) {
                throw ModelException(429, "Local daily request budget reached for $key; wait for reset or raise the provider/model RPD limit", retryable = false, code = "local_daily_request_budget")
            }
            if (reservation != null) return Permit(key, reservation)
            sleepMs(waitMs.coerceAtLeast(25L))
        }
    }

    private suspend fun updatePanel(key: String, fitted: TokenEstimator.Fitted, limits: RateLimits) {
        val now = nowMs()
        mutex.withLock {
            val list = reservations[key].orEmpty()
            val minute = list.filter { now - it.atMs <= MINUTE }
            _panel.value = TokenPanelState(
                key = key,
                breakdown = fitted.before,
                fitted = fitted.after,
                actions = fitted.actions,
                minuteInput = minute.sumOf { it.inputTokens },
                minuteTotal = minute.sumOf { it.inputTokens + it.outputTokens },
                minuteRequests = minute.size,
                dayRequests = list.count { now - it.atMs <= DAY },
                limits = limits,
                updatedAtMs = now,
            )
        }
    }

    /** Test hook. */
    suspend fun reset() = mutex.withLock {
        reservations.clear()
        _panel.value = TokenPanelState()
        nowMs = System::currentTimeMillis
        sleepMs = { delay(it) }
    }
}
