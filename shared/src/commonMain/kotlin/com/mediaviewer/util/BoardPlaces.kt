package com.mediaviewer.util

/**
 * Where everything on a profile's board goes: stacks side by side, [columns]
 * to a line, and dividers ([wide]) across all of it, with a new line of stacks
 * after each. Counted in lines of stacks and dividers, not in pixels, so
 * a board that changes its size keeps its places.
 */
class BoardPlaces(val order: List<String>, wide: (String) -> Boolean, val columns: Int) {
    /** [rows] lines of stacks and [bands] dividers are above it. */
    data class Spot(val column: Int, val rows: Int, val bands: Int)

    val spots = ArrayList<Spot>()
    /** Where the next stack would be. */
    val next: Spot
    init {
        var column = 0; var rows = 0; var bands = 0
        for (key in order) {
            if (wide(key)) {
                if (column > 0) { rows++; column = 0 }
                spots += Spot(0, rows, bands++)
            } else {
                spots += Spot(column, rows, bands)
                if (++column == columns) { column = 0; rows++ }
            }
        }
        next = Spot(column, rows, bands)
    }
    /** How many lines of stacks there are. */
    val rows: Int = next.rows + if (next.column > 0) 1 else 0
    val bands: Int = next.bands

    companion object {
        /** The + that makes a new stack, among the others while a profile's edited. */
        const val ADD = "add"

        /** Where a stack that isn't anywhere yet goes in [order]: after the last
         *  stack, over any dividers that are under all of them. */
        fun end(order: List<String>, wide: (String) -> Boolean): Int = order.indexOfLast { !wide(it) } + 1

        /** [order] with the + where the stack it makes will be. */
        fun withAdd(order: List<String>, wide: (String) -> Boolean): List<String> =
            (order - ADD).let { it.toMutableList().apply { add(end(it, wide), ADD) } }

        fun height(spot: Spot, row: Float, band: Float): Float = spot.rows * row + spot.bands * band

        /**
         * [order] with [key] where it's being held now: its middle is at
         * [middle] and its top at [top], from the board's own. A divider goes
         * between two lines of stacks (whichever are nearest); a stack goes to the
         * side of each divider that it's on. Null: it's where it should be, as
         * far as the dividers go.
         */
        fun moved(order: List<String>, wide: (String) -> Boolean, columns: Int, key: String, top: Float, middle: Float, row: Float, band: Float, bandSize: Float): List<String>? {
            val to = put(order, wide, columns, key, top, middle, row, band, bandSize) ?: return null
            // (The + keeps to its own place, whatever is moved past it.)
            return (if (ADD in order) withAdd(to, wide) else to).takeIf { it != order }
        }

        private fun put(order: List<String>, wide: (String) -> Boolean, columns: Int, key: String, top: Float, middle: Float, row: Float, band: Float, bandSize: Float): List<String>? {
            val from = order.indexOf(key)
            if (from < 0) return null
            val others = order - key
            if (wide(key)) {
                // (Told from how the rest lie without it, which doesn't change as it moves.)
                val rest = BoardPlaces(others, wide, columns)
                val end = Spot(0, rest.rows, rest.bands)
                val to = (0..others.size).filter { it == others.size || rest.spots[it].column == 0 }
                    .minByOrNull { kotlin.math.abs(height(if (it == others.size) end else rest.spots[it], row, band) - top) } ?: return null
                return if (to == from) null else others.toMutableList().apply { add(to, key) }
            }
            val now = BoardPlaces(order, wide, columns)
            for ((i, other) in order.withIndex()) {
                if (!wide(other)) continue
                val center = height(now.spots[i], row, band) + bandSize / 2
                if (i > from && middle > center || i < from && middle < center) {
                    val at = others.indexOf(other)
                    // (Down past it: it's the first one under it. Up: the last one above.)
                    return others.toMutableList().apply { add(if (i > from) at + 1 else at, key) }
                }
            }
            return null
        }
    }
}
