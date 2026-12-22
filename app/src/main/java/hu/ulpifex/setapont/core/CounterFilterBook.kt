package hu.ulpifex.setapont.core

/**
 * The bookkeeping between the hardware step counter's totals and [WalkFilter]'s decisions about the step detector's
 * steps (both report the same steps). Every counted step is either
 * - booked with the counter reading, and taken back from a later reading if it turns out not to be walking
 *   ([rejectedUnbooked]), or
 * - held back from the reading while undecided ([undecidedHeld]) and added later if it turns out to be walking
 *   ([acceptedLater]).
 * Decisions come oldest first, so they apply to the held-back steps first. Pure Kotlin, tested on the JVM.
 */
class CounterFilterBook {
    var rejectedUnbooked = 0
        private set
    var undecidedHeld = 0
        private set
    var acceptedLater = 0
        private set
    private var rejectedDay = Long.MIN_VALUE
    private var lastNewUndecided = 0

    /** Records decided steps; [today] keeps yesterday's rejections from being taken from today's steps. */
    fun onOutcomes(outcomes: List<WalkFilter.Outcome>, today: Long) {
        for (o in outcomes) {
            val held = minOf(o.count, undecidedHeld)
            undecidedHeld -= held
            if (o.accepted) {
                acceptedLater += held
            } else if (o.count > held) {
                if (rejectedDay != today) rejectedUnbooked = 0
                rejectedDay = today
                rejectedUnbooked += o.count - held
            }
        }
    }

    /** How many steps of the next counter reading to hold back, with [undecidedNow] steps undecided in the filter. */
    fun deduction(undecidedNow: Int): Int {
        lastNewUndecided = (undecidedNow - undecidedHeld).coerceAtLeast(0)
        return rejectedUnbooked + lastNewUndecided
    }

    /** After the reading was booked: [deducted] steps were actually held back (at most the reading's steps). */
    fun afterBooking(deducted: Int, firstReading: Boolean, undecidedNow: Int) {
        if (firstReading) {
            // The starting point: nothing before it was counted, so nothing is to be taken back either.
            rejectedUnbooked = 0
            undecidedHeld = undecidedNow
            return
        }
        var used = deducted
        val fromRejected = minOf(used, rejectedUnbooked)
        rejectedUnbooked -= fromRejected
        used -= fromRejected
        undecidedHeld += minOf(used, lastNewUndecided)
    }

    /** Steps to add now (held back earlier, then found to be walking). */
    fun takeAcceptedLater(): Int = acceptedLater.also { acceptedLater = 0 }

    fun reset() {
        rejectedUnbooked = 0
        undecidedHeld = 0
        acceptedLater = 0
        lastNewUndecided = 0
    }
}
