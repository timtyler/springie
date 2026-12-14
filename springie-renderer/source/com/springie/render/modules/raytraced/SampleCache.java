// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

/**
 * Per-tile cache of coarse-to-fine sample results (Tim, 2026-12-13):
 * neighbouring blocks share edge samples, quadrant and intermediate
 * splits revisit corners, and a non-uniform min block's full trace
 * retraces the corners its uniformity test just sampled. Keyed by
 * tile-local cell coordinates, storing the primitive hit (null for a
 * miss, including occupancy-grid-vetoed misses) and its shaded
 * colour, so each distinct sample point in a tile costs at most one
 * primary ray.
 *
 * <p>Buffers are ThreadLocal and reused across tiles and frames: a
 * 167x167 tile is ~28k cells, and fresh prim/rgb/stamp arrays per
 * tile per frame would be real GC churn. A generation stamp marks
 * entries from the current tile, so beginning a tile is O(1) (plus
 * dropping the previous tile's primitive references, so a dead
 * scene's primitives are not retained). One tile is rendered by one
 * worker thread and the coarse-to-fine path never reenters itself
 * on a thread, so no synchronization is needed.
 *
 * <p>Caching reuses the first shade computed for a point. shade()
 * jitters soft-shadow and ambient-occlusion rays, so a retraced
 * point could previously shade very slightly differently; reusing
 * one shade is more consistent, and identical when those effects
 * are off.
 */
final class SampleCache {
  private static final ThreadLocal<SampleCache> LOCAL =
      new ThreadLocal<SampleCache>() {
        @Override
        protected SampleCache initialValue() {
          return new SampleCache();
        }
      };

  private Primitive[] prim = new Primitive[0];

  private int[] rgb = new int[0];

  private int[] stamp = new int[0];

  private int[] used = new int[0];

  private int used_count;

  private int cells_x;

  private int cells_y;

  // One overflow slot for a sample outside the tile's cell bounds
  // (index -2): traced and read back immediately, never found again.
  private Primitive overflow_prim;

  private int overflow_rgb;

  private int generation;

  private SampleCache() {
    // One per thread, via begin().
  }

  /**
   * The calling thread's cache, reset for a tile of cw by ch cells.
   * Entries from the previous tile become invisible (generation
   * bump) and their primitive references are dropped.
   */
  static SampleCache begin(final int cw, final int ch) {
    final SampleCache cache = LOCAL.get();
    cache.reset(cw, ch);
    return cache;
  }

  private void reset(final int cw, final int ch) {
    for (int i = 0; i < this.used_count; i++) {
      this.prim[this.used[i]] = null;
    }
    this.used_count = 0;
    final int cells = Math.max(0, cw) * Math.max(0, ch);
    if (cells > this.prim.length) {
      final int capacity = Math.max(cells, this.prim.length * 2);
      this.prim = new Primitive[capacity];
      this.rgb = new int[capacity];
      this.stamp = new int[capacity];
      this.used = new int[capacity];
      this.generation = 0;
    }
    this.cells_x = Math.max(0, cw);
    this.cells_y = Math.max(0, ch);
    this.overflow_prim = null;
    this.generation++;
    if (this.generation == Integer.MAX_VALUE) {
      java.util.Arrays.fill(this.stamp, 0);
      this.generation = 1;
    }
  }

  /**
   * The cache index for cell (cx, cy) if this tile has already
   * sampled it, else -1. The index stays valid until the next
   * begin() on this thread.
   */
  int find(final int cx, final int cy) {
    if (cx < 0 || cy < 0 || cx >= this.cells_x || cy >= this.cells_y) {
      return -1;
    }
    final int index = cy * this.cells_x + cx;
    return this.stamp[index] == this.generation ? index : -1;
  }

  /** Records a sample result; returns its cache index. */
  int store(final int cx, final int cy, final Primitive primitive,
      final int colour) {
    if (cx < 0 || cy < 0 || cx >= this.cells_x || cy >= this.cells_y) {
      this.overflow_prim = primitive;
      this.overflow_rgb = colour;
      return -2;
    }
    final int index = cy * this.cells_x + cx;
    if (this.stamp[index] != this.generation) {
      this.stamp[index] = this.generation;
      this.used[this.used_count++] = index;
    }
    this.prim[index] = primitive;
    this.rgb[index] = colour;
    return index;
  }

  /** The primitive at a cache index from find()/store(), or null. */
  Primitive primAt(final int index) {
    return index == -2 ? this.overflow_prim : this.prim[index];
  }

  /** The shaded colour at a cache index (0 for a miss). */
  int rgbAt(final int index) {
    return index == -2 ? this.overflow_rgb : this.rgb[index];
  }
}
