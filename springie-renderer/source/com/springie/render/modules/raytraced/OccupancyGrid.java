// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

/**
 * Screen-space occupancy grid for the ray tracer (Tim, 2026-12-13): a
 * coarse boolean grid over the canvas, one cell per
 * {@link #CELL_SIZE} by {@link #CELL_SIZE} pixels. The renderer marks
 * every element's screen box into it while computing the tiles' dirty
 * rectangles; the coarse-to-fine tile renderer then skips any block
 * whose screen rectangle touches no marked cell, firing zero rays into
 * space the geometry walk has already proved blank. That replaces the
 * old thin-cable perimeter probe, which traced the entire perimeter of
 * every all-miss block (124 rays for a blank 32x32 block) and still
 * missed a cable lying wholly inside the block.
 *
 * <p>Marking is conservative: boxes are the same padded screen boxes
 * the dirty-rectangle walk unions (plus the pixellation bleed), so a
 * pixel that can paint geometry always sits in a marked cell. The
 * converse is not true -- a marked cell may hold no geometry (the
 * corners of a node's square box, the inside of a face's bounding
 * box) -- those blocks simply trace as before.
 */
final class OccupancyGrid {
  /** Cell edge in screen pixels. Smaller is tighter but marks slower. */
  static final int CELL_SIZE = 8;

  private final int width;

  private final int height;

  private final int cells_x;

  private final int cells_y;

  private final boolean[] marked;

  private int marked_count;

  OccupancyGrid(final int width, final int height) {
    this.width = Math.max(0, width);
    this.height = Math.max(0, height);
    this.cells_x = Math.max(0, (width + CELL_SIZE - 1) / CELL_SIZE);
    this.cells_y = Math.max(0, (height + CELL_SIZE - 1) / CELL_SIZE);
    this.marked = new boolean[this.cells_x * this.cells_y];
  }

  /**
   * Marks every cell the inclusive screen rectangle touches, clamped
   * to the canvas. A rectangle wholly off-canvas marks nothing.
   */
  void markBox(final long x0, final long y0, final long x1, final long y1) {
    if (this.cells_x == 0 || this.cells_y == 0 || x1 < x0 || y1 < y0
        || x1 < 0 || y1 < 0 || x0 >= this.width || y0 >= this.height) {
      return;
    }
    final int cx0 = clampCell(x0, this.cells_x);
    final int cy0 = clampCell(y0, this.cells_y);
    final int cx1 = clampCell(x1, this.cells_x);
    final int cy1 = clampCell(y1, this.cells_y);
    for (int cy = cy0; cy <= cy1; cy++) {
      final int row = cy * this.cells_x;
      for (int cx = cx0; cx <= cx1; cx++) {
        if (!this.marked[row + cx]) {
          this.marked[row + cx] = true;
          this.marked_count++;
        }
      }
    }
  }

  /**
   * True when any cell the inclusive screen rectangle touches is
   * marked. A rectangle wholly off-canvas touches no cell, so it is
   * unmarked -- correct, as no geometry can paint off-canvas.
   */
  boolean anyMarked(final long x0, final long y0, final long x1,
      final long y1) {
    if (this.cells_x == 0 || this.cells_y == 0 || x1 < x0 || y1 < y0
        || x1 < 0 || y1 < 0 || x0 >= this.width || y0 >= this.height) {
      return false;
    }
    final int cx0 = clampCell(x0, this.cells_x);
    final int cy0 = clampCell(y0, this.cells_y);
    final int cx1 = clampCell(x1, this.cells_x);
    final int cy1 = clampCell(y1, this.cells_y);
    for (int cy = cy0; cy <= cy1; cy++) {
      final int row = cy * this.cells_x;
      for (int cx = cx0; cx <= cx1; cx++) {
        if (this.marked[row + cx]) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * True when the cell containing screen pixel (x, y) is marked.
   * A pixel off-canvas sits in no cell, so it is unmarked: no
   * element can paint there. The coarse-to-fine renderer vetoes a
   * sample ray through an unmarked pixel outright -- marking is
   * conservative, so that ray is a proved miss (Tim, 2026-12-13).
   */
  boolean isMarked(final int x, final int y) {
    if (x < 0 || y < 0 || x >= this.width || y >= this.height) {
      return false;
    }
    return this.marked[(y / CELL_SIZE) * this.cells_x + x / CELL_SIZE];
  }

  /** How many cells are marked; for tests and diagnostics. */
  int markedCellCount() {
    return this.marked_count;
  }

  /** Total cells in the grid; for tests and diagnostics. */
  int cellCount() {
    return this.cells_x * this.cells_y;
  }

  /**
   * The cell index a screen coordinate falls in, clamped to the grid:
   * coordinates off the left/top edge land in cell 0 and ones off the
   * right/bottom in the last cell, so a rectangle straddling the edge
   * covers the edge cells. (Wholly off-canvas rectangles are rejected
   * by the callers before this is reached.) Floor division, so
   * negative coordinates map to the cell they would fall in.
   */
  private static int clampCell(final long coord, final int cells) {
    final long cell = Math.floorDiv(coord, CELL_SIZE);
    if (cell < 0) {
      return 0;
    }
    if (cell >= cells) {
      return cells - 1;
    }
    return (int) cell;
  }
}
