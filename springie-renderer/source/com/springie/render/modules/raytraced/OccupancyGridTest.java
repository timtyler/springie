// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The occupancy grid: marking element screen boxes into 8x8 cells and
 * asking whether a block's screen rectangle touches any marked cell.
 * The query must never say "blank" about a rectangle that overlaps a
 * marked box, and must say it about rectangles clear of every box.
 */
public class OccupancyGridTest {
  @Test
  public void emptyGridMarksNothing() {
    final OccupancyGrid grid = new OccupancyGrid(128, 96);
    assertEquals(0, grid.markedCellCount());
    assertFalse(grid.anyMarked(0, 0, 127, 95));
    assertFalse(grid.anyMarked(40, 40, 71, 71));
  }

  @Test
  public void markedBoxIsFoundAndClearSpaceIsNot() {
    final OccupancyGrid grid = new OccupancyGrid(128, 128);
    grid.markBox(40, 40, 47, 47);
    assertEquals(1, grid.markedCellCount(),
        "an 8x8 box aligned to the grid marks one cell");
    assertTrue(grid.anyMarked(40, 40, 47, 47));
    assertTrue(grid.anyMarked(0, 0, 127, 127),
        "a whole-canvas query touches the marked cell");
    assertTrue(grid.anyMarked(32, 40, 63, 47),
        "a block straddling the marked cell sees it");
    assertFalse(grid.anyMarked(48, 40, 79, 47),
        "the block right of the marked cell is blank");
    assertFalse(grid.anyMarked(0, 0, 39, 39),
        "the block above-left of the marked cell is blank");
  }

  @Test
  public void boxStraddlingCellsMarksThemAll() {
    final OccupancyGrid grid = new OccupancyGrid(128, 128);
    // 44..51 crosses the cell boundary at 48 on both axes: 2x2 cells.
    grid.markBox(44, 44, 51, 51);
    assertEquals(4, grid.markedCellCount());
    assertTrue(grid.anyMarked(48, 48, 55, 55));
    assertFalse(grid.anyMarked(56, 56, 63, 63));
  }

  @Test
  public void markingIsClampedToTheCanvas() {
    final OccupancyGrid grid = new OccupancyGrid(64, 64);
    grid.markBox(-100, -100, 7, 7);
    assertEquals(1, grid.markedCellCount(),
        "only the top-left cell is on-canvas");
    assertTrue(grid.anyMarked(0, 0, 7, 7));
    grid.markBox(56, 56, 10000, 10000);
    assertEquals(2, grid.markedCellCount());
    assertTrue(grid.anyMarked(56, 56, 63, 63));
  }

  @Test
  public void whollyOffCanvasBoxMarksNothing() {
    final OccupancyGrid grid = new OccupancyGrid(64, 64);
    grid.markBox(-100, 10, -50, 20);
    grid.markBox(10, -100, 20, -50);
    grid.markBox(100, 10, 200, 20);
    grid.markBox(10, 100, 20, 200);
    assertEquals(0, grid.markedCellCount());
    assertFalse(grid.anyMarked(-100, 10, -50, 20),
        "an off-canvas query touches no cell");
    assertFalse(grid.anyMarked(0, 0, 63, 63));
  }

  @Test
  public void degenerateBoxesAndQueriesAreEmpty() {
    final OccupancyGrid grid = new OccupancyGrid(64, 64);
    grid.markBox(20, 20, 10, 30);
    assertEquals(0, grid.markedCellCount());
    grid.markBox(8, 8, 15, 15);
    assertFalse(grid.anyMarked(30, 30, 20, 40),
        "an inverted query rectangle touches nothing");
  }

  @Test
  public void partialEdgeCellsAreCovered() {
    // 100 pixels is 12 full cells plus a 4-pixel sliver cell.
    final OccupancyGrid grid = new OccupancyGrid(100, 100);
    assertEquals(13 * 13, grid.cellCount());
    grid.markBox(96, 96, 99, 99);
    assertEquals(1, grid.markedCellCount());
    assertTrue(grid.anyMarked(92, 92, 99, 99));
    assertFalse(grid.anyMarked(88, 88, 95, 95));
  }

  @Test
  public void pointQuerySeesOnlyItsOwnCell() {
    // The per-point veto query: a pixel is marked only when its own
    // cell is, however near a marked cell it sits.
    final OccupancyGrid grid = new OccupancyGrid(128, 128);
    grid.markBox(40, 40, 47, 47);
    assertTrue(grid.isMarked(40, 40));
    assertTrue(grid.isMarked(47, 47));
    assertTrue(grid.isMarked(44, 44));
    assertFalse(grid.isMarked(39, 44), "one pixel left is another cell");
    assertFalse(grid.isMarked(48, 44), "one pixel right is another cell");
    assertFalse(grid.isMarked(44, 39));
    assertFalse(grid.isMarked(44, 48));
    assertFalse(grid.isMarked(-1, 44), "off-canvas is unmarked");
    assertFalse(grid.isMarked(44, -1));
    assertFalse(grid.isMarked(128, 44));
    assertFalse(grid.isMarked(44, 128));
  }

  @Test
  public void remarkingACellCountsOnce() {
    final OccupancyGrid grid = new OccupancyGrid(64, 64);
    grid.markBox(0, 0, 7, 7);
    grid.markBox(0, 0, 7, 7);
    grid.markBox(2, 2, 5, 5);
    assertEquals(1, grid.markedCellCount());
  }
}
