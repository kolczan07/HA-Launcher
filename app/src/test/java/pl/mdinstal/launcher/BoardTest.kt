package pl.mdinstal.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardTest {
    private fun app(name: String) = Item(0, Type.APP, key = "$name/.Main#0")

    private fun valid(board: Board) {
        val items = board.items
        items.forEach { item ->
            assertTrue(item.x >= 0 && item.x + item.w <= Board.cols(item.page))
            assertTrue(item.y >= 0 && item.y + item.h <= Board.rows(item.page))
            assertFalse(items.any { it.id != item.id && it.overlaps(item.page, item.x, item.y, item.w, item.h) })
        }
        assertEquals(items.size, items.map { it.id }.distinct().size)
    }

    @Test
    fun appOnAppMakesFolderAndBack() {
        val board = Board()
        board.add(app("a"))
        val b = board.add(app("b"))!!
        assertTrue(board.drop(b, 0, 0, 0))
        val folder = board.items.single()
        assertEquals(Type.FOLDER, folder.type)
        assertEquals(listOf("a/.Main#0", "b/.Main#0"), folder.apps)
        board.takeOut(folder.id, "a/.Main#0")
        assertEquals(Type.APP, board.items.single().type)
        assertEquals("b/.Main#0", board.items.single().key)
    }

    @Test
    fun bigItemPushesOthersAside() {
        val board = Board()
        repeat(4) { board.add(app("a$it")) }
        val tile = board.add(Item(0, Type.TILE, w = 2, key = "light.salon"))!!
        assertTrue(board.drop(tile, 0, 1, 0))
        assertEquals(1, board[tile.id]!!.x)
        assertEquals(0, board[tile.id]!!.y)
        assertEquals(5, board.items.size)
        valid(board)
    }

    @Test
    fun fullPageRefusesWithoutChanges() {
        val board = Board()
        repeat(Board.COLS * Board.ROWS) { board.add(app("a$it")) }
        val before = board.items
        assertFalse(board.drop(Item(0, Type.WIDGET, w = 2, h = 2, key = "5"), 0, 0, 0))
        assertEquals(before, board.items)
        assertEquals(1, board.add(app("next"))!!.page)
    }

    @Test
    fun dockTakesOnlySmallItems() {
        val board = Board()
        assertFalse(board.drop(Item(0, Type.WIDGET, w = 2, key = "5"), Board.DOCK, 0, 0))
        assertTrue(board.drop(Item(0, Type.TILE, w = 2, key = "light.salon"), Board.DOCK, 3, 0))
        assertEquals(1, board.items.single().w)
        valid(board)
    }

    @Test
    fun resizeStopsAtNeighboursAndEdges() {
        val board = Board()
        val tile = board.add(Item(0, Type.TILE, w = 2, key = "light.salon"))!!
        board.add(app("a"))
        assertFalse(board.resize(tile.id, 0, 0, 3, 1))
        assertFalse(board.resize(tile.id, 0, 0, 5, 1))
        assertFalse(board.resize(tile.id, 0, 0, 0, 1))
        assertTrue(board.resize(tile.id, 0, 0, 2, 2))
        valid(board)
    }

    @Test
    fun uninstallCleansDesktopAndFolders() {
        val board = Board(
            listOf(
                Item(1, Type.APP, key = "a/.Main#0"),
                Item(2, Type.FOLDER, x = 1, name = "Praca", apps = listOf("a/.Main#0", "b/.Main#0")),
                Item(3, Type.APP, x = 2, key = "a/.Main#10"),
            )
        )
        board.removePackage("a", 0)
        assertEquals(listOf("b/.Main#0", "a/.Main#10"), board.items.map { it.key })
    }

    @Test
    fun addsPagesLeftOfMain() {
        val board = Board()
        assertTrue(board.drop(app("a"), 0, 0, 0))
        assertTrue(board.insertLeft())
        assertEquals(1, board.main)
        assertEquals(1, board.items.single().page)
        // Nieużyta strona znika, a główna wraca na swój numer
        assertEquals(0, board.closeGaps()(1))
        assertEquals(0, board.main)
        assertTrue(board.insertLeft())
        assertTrue(board.drop(app("b"), 0, 0, 0))
        assertEquals(1, board.closeGaps()(1))
        assertEquals(1, board.main)
        assertEquals(2, board.pageCount)
    }

    @Test
    fun keepsEmptyMainPage() {
        val board = Board()
        assertTrue(board.insertLeft())
        assertTrue(board.drop(app("a"), 0, 0, 0))
        board.closeGaps()
        assertEquals(1, board.main)
        assertEquals(2, board.pageCount)
    }

    @Test
    fun savesAndClosesEmptyPages() {
        val board = Board()
        assertTrue(board.drop(app("a"), 0, 2, 3))
        assertTrue(board.drop(app("b"), 3, 0, 0))
        board.closeGaps()
        assertEquals(2, board.pageCount)
        assertEquals(board.items, Board.parse(board.serialize()).items)
        assertEquals(0, Board.parse("zepsute").items.size)
        assertNull(board[99])
    }

    @Test
    fun dockHoldsFiveAndDesktopFour() {
        val board = Board()
        repeat(5) { assertTrue(board.drop(app("d$it"), Board.DOCK, it, 0)) }
        assertEquals(listOf(0, 1, 2, 3, 4), board.on(Board.DOCK).map { it.x })
        assertFalse(board.drop(Item(0, Type.CHAT, w = 4, h = 2), Board.DOCK, 4, 0))
        assertTrue(board.drop(app("p"), 0, 4, 0))
        assertEquals(3, board.on(0).single().x)
        valid(board)
    }
}
