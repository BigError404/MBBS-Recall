package in.mbbsrecall.nativeapp

import kotlin.math.*
import kotlin.random.Random

/** FSRS-6 core memory-state transition for topic-level, day-based reviews. */
object Fsrs6 {
    private val w = doubleArrayOf(
        .212, 1.2931, 2.3065, 8.2956, 6.4133, .8334, 3.0194, .001,
        1.8722, .1666, .796, 1.4835, .0614, .2629, 1.6483, .6014,
        1.8729, .5425, .0912, .0658, .1542
    )
    data class Result(val stability: Double, val difficulty: Double, val intervalDays: Int, val retrievability: Double)

    fun schedule(
        oldStability: Double?, oldDifficulty: Double?, elapsedDays: Double,
        rating: Int, desiredRetention: Double = .90, maxInterval: Int = 36500
    ): Result {
        require(rating in 1..4)
        require(desiredRetention in .70.. .99)
        val s: Double
        val d: Double
        val r: Double
        if (oldStability == null || oldDifficulty == null) {
            s = w[rating - 1].coerceIn(.1, 36500.0)
            d = (w[4] - exp(w[5] * (rating - 1)) + 1).coerceIn(1.0, 10.0)
            r = 1.0
        } else {
            val prevS = oldStability.coerceIn(.001, 36500.0)
            val prevD = oldDifficulty.coerceIn(1.0, 10.0)
            val decay = -w[20]
            val factor = 0.9.pow(1.0 / decay) - 1.0
            r = (1.0 + factor * max(0.0, elapsedDays) / prevS).pow(decay).coerceIn(0.0, 1.0)
            s = if (elapsedDays < 1.0) {
                val inc = exp(w[17] * (rating - 3 + w[18])) * prevS.pow(-w[19])
                val candidate = prevS * inc
                if (rating >= 3) max(candidate, prevS) else candidate
            } else if (rating == 1) {
                min(w[11] * prevD.pow(-w[12]) * ((prevS + 1).pow(w[13]) - 1) *
                    exp((1 - r) * w[14]), prevS)
            } else {
                val hardPenalty = if (rating == 2) w[15] else 1.0
                val easyBonus = if (rating == 4) w[16] else 1.0
                val inc = exp(w[8]) * (11 - prevD) * prevS.pow(-w[9]) *
                    (exp((1 - r) * w[10]) - 1) * hardPenalty * easyBonus + 1
                prevS * inc
            }.coerceIn(.001, 36500.0)

            val delta = -w[6] * (rating - 3)
            val damped = delta * (10 - prevD) / 9
            val target = (w[4] - exp(w[5] * 3) + 1).coerceIn(1.0, 10.0)
            d = (w[7] * target + (1 - w[7]) * (prevD + damped)).coerceIn(1.0, 10.0)
        }
        val decay = -w[20]
        val factor = 0.9.pow(1.0 / decay) - 1.0
        val raw = (s / factor * (desiredRetention.pow(1.0 / decay) - 1.0))
        val days = raw.roundToInt().coerceIn(1, maxInterval)
        return Result(s, d, days, r)
    }
}
