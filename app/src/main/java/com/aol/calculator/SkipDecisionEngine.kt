package com.aol.calculator

import kotlin.math.min
import kotlin.random.Random

object SkipDecisionEngine {
    const val MIN_CASES_BEFORE_SKIP = 4
    const val HARD_FLOOR_STREAK = 21
    private const val HARD_FLOOR_CHANCE_PERCENT = 90.0
    private const val MAX_CHANCE_PERCENT = 98.0
    private const val BASE_CHANCE_OFFSET = 2.0
    private const val BASE_CHANCE_QUADRATIC_FACTOR = 0.30
    private val SYMBOL_FACTORS: Map<Int, Double> = mapOf(
        1 to 0.55,
        2 to 0.70,
        3 to 0.90,
        4 to 1.15,
        5 to 1.45,
    )
    private const val MEANING_FACTOR_MEANINGFUL = 0.75
    private const val MEANING_FACTOR_ABSTRACT = 1.00
    private val DISTRACTION_FACTORS: Map<Int, Double> = mapOf(
        0 to 1.00,
        1 to 1.10,
        2 to 1.25,
        3 to 1.50,
    )
    data class DecisionResult(
        val shouldSkip: Boolean,
        val skipChancePercent: Double,
        val randomRoll: Double,
        val casesSinceLastSkip: Int,
    )
    fun symbolFactor(symbolCount: Int): Double =
        SYMBOL_FACTORS[symbolCount.coerceIn(1, 5)] ?: SYMBOL_FACTORS.getValue(5)

    fun meaningFactor(meaningful: Boolean): Double =
        if (meaningful) MEANING_FACTOR_MEANINGFUL else MEANING_FACTOR_ABSTRACT
    fun distractionFactor(distractionLevel: Int): Double =
        DISTRACTION_FACTORS[distractionLevel.coerceIn(0, 3)] ?: DISTRACTION_FACTORS.getValue(0)
    fun baseChance(casesSinceLastSkip: Int): Double {
        if (casesSinceLastSkip < MIN_CASES_BEFORE_SKIP) return 0.0
        val x = (casesSinceLastSkip - MIN_CASES_BEFORE_SKIP).toDouble()
        var chance = BASE_CHANCE_OFFSET + BASE_CHANCE_QUADRATIC_FACTOR * x * x
        if (casesSinceLastSkip >= HARD_FLOOR_STREAK) chance = maxOf(chance, HARD_FLOOR_CHANCE_PERCENT)
        return min(chance, MAX_CHANCE_PERCENT)
    }
    fun skipChancePercent(
        casesSinceLastSkip: Int,
        symbolCount: Int,
        meaningful: Boolean,
        distractionLevel: Int,
    ): Double {
        val chance = baseChance(casesSinceLastSkip) *
            symbolFactor(symbolCount) *
            meaningFactor(meaningful) *
            distractionFactor(distractionLevel)
        return min(chance, MAX_CHANCE_PERCENT)
    }
    fun rollRandom(random: Random = Random.Default): Double = random.nextDouble()

    fun decide(
        casesSinceLastSkip: Int,
        symbolCount: Int,
        meaningful: Boolean,
        distractionLevel: Int,
        random: Random = Random.Default,
    ): DecisionResult {
        val chance = skipChancePercent(casesSinceLastSkip, symbolCount, meaningful, distractionLevel)
        val roll = rollRandom(random)
        val skip = roll < (chance / 100.0)
        return DecisionResult(
            shouldSkip = skip,
            skipChancePercent = chance,
            randomRoll = roll,
            casesSinceLastSkip = casesSinceLastSkip,
        )
    }
    fun nextCasesSinceLastSkip(result: DecisionResult): Int =
        if (result.shouldSkip) 0 else result.casesSinceLastSkip + 1
}
