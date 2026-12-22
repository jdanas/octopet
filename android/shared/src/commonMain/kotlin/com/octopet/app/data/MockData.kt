package com.octopet.app.data

object MockData {

    val user = User(
        username = "octocoder",
        displayName = "Riley Chen",
        joinedAt = "Mar 2023",
    )

    val stats = Stats(
        totalContributions = 342,
        currentStreak = 23,
        longestStreak = 47,
        thisWeek = 38,
        thisMonth = 127,
        commits = 284,
        prs = 31,
        issues = 27,
        prsThisMonth = 5,
        issuesThisMonth = 3,
        reviewsThisMonth = 9,
    )

    /** 53 weeks × 7 days of seeded contribution counts (matches the JS prototype). */
    fun generateContributionGrid(): List<List<Int>> {
        var seed = 42L
        fun rand(): Double {
            seed = (seed * 9301L + 49297L) % 233280L
            return seed.toDouble() / 233280.0
        }

        val weeks = 53
        val grid = mutableListOf<List<Int>>()
        for (w in 0 until weeks) {
            val week = mutableListOf<Int>()
            for (d in 0 until 7) {
                val isWeekend = d == 0 || d == 6
                val baseChance = if (isWeekend) 0.4 else 0.75
                var count = 0
                if (rand() < baseChance) {
                    val r = rand()
                    count = when {
                        r < 0.5  -> (rand() * 3).toInt() + 1
                        r < 0.8  -> (rand() * 5).toInt() + 4
                        r < 0.95 -> (rand() * 8).toInt() + 9
                        else     -> (rand() * 10).toInt() + 17
                    }
                }
                if (w >= weeks - 2 && !isWeekend && count == 0) {
                    count = (rand() * 6).toInt() + 2
                }
                week.add(count)
            }
            grid.add(week)
        }
        grid[weeks - 1] = grid[weeks - 1].toMutableList().also { it[6] = 7 }
        return grid
    }

    fun contribLevel(count: Int): Int = when {
        count == 0  -> 0
        count <= 3  -> 1
        count <= 8  -> 2
        count <= 16 -> 3
        else        -> 4
    }
}
