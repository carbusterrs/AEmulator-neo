/* Minigames logic tests, 2026-12-24. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GamesLogicTest {

    @Test fun game2048MergesLeft() {
        val board = listOf(2, 2, 4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        val (next, gained) = Game2048Logic.move(board, 0)
        assertEquals(listOf(4, 4, 0, 0), next.take(4))
        assertEquals(4, gained)
    }

    @Test fun game2048NoMoveKeepsBoard() {
        val board = listOf(2, 4, 8, 16, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        val (next, gained) = Game2048Logic.move(board, 0)
        assertEquals(board, next)
        assertEquals(0, gained)
    }

    @Test fun game2048MergesDown() {
        val board = MutableList(16) { 0 }
        board[0] = 2; board[4] = 2
        val (next, gained) = Game2048Logic.move(board, 3)
        assertEquals(4, next[12])
        assertEquals(4, gained)
    }

    @Test fun tetraminoClearsFullRows() {
        val board = listOf(
            IntArray(10), IntArray(10) { 1 }, IntArray(10) { 2 },
        )
        val (next, cleared) = TetraminoLogic.clearLines(board)
        assertEquals(2, cleared)
        assertEquals(3, next.size)
        assertTrue(next.all { row -> row.all { it == 0 } })
    }

    @Test fun brickBlastPlacement() {
        val empty = List(64) { false }
        val domino = listOf(0 to 0, 1 to 0)
        assertTrue(BrickBlastLogic.canPlace(empty, 8, domino, 0, 0))
        assertFalse(BrickBlastLogic.canPlace(empty, 8, domino, 7, 0))
        val full = List(64) { true }
        assertFalse(BrickBlastLogic.anyMove(full, 8, listOf(domino)))
        assertTrue(BrickBlastLogic.anyMove(empty, 8, listOf(domino)))
    }

    @Test fun repeatersSequenceGrowsByOne() {
        val rnd = Random(42)
        var seq = emptyList<Int>()
        repeat(5) { seq = RepeatersLogic.nextSequence(seq, 6, rnd) }
        assertEquals(5, seq.size)
        assertTrue(seq.all { it in 0 until 6 })
    }
}
