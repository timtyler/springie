// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The per-tile sample cache: a point sampled once in a tile is
 * found again instead of retraced; a new tile (begin) sees none of
 * the previous tile's entries; buffers grow to larger tiles.
 */
public class SampleCacheTest {
  @Test
  public void storedSampleIsFoundAgain() {
    final SampleCache cache = SampleCache.begin(32, 32);
    assertEquals(-1, cache.find(3, 4), "unsampled cell is absent");
    final Primitive prim = new RTSphere(0, 0, 0, 10, 0xFFFFFF);
    final int index = cache.store(3, 4, prim, 0xFF112233);
    assertEquals(index, cache.find(3, 4));
    assertSame(prim, cache.primAt(index));
    assertEquals(0xFF112233, cache.rgbAt(index));
    assertEquals(-1, cache.find(4, 3), "the transposed cell is absent");
  }

  @Test
  public void storedMissIsFoundAgain() {
    final SampleCache cache = SampleCache.begin(32, 32);
    final int index = cache.store(0, 0, null, 0);
    assertEquals(index, cache.find(0, 0),
        "a miss (traced or grid-vetoed) is cached like a hit");
    assertNull(cache.primAt(index));
    assertEquals(0, cache.rgbAt(index));
  }

  @Test
  public void newTileSeesNoOldEntries() {
    SampleCache cache = SampleCache.begin(32, 32);
    cache.store(3, 4, new RTSphere(0, 0, 0, 10, 0xFFFFFF), 0xFF000001);
    cache = SampleCache.begin(32, 32);
    assertEquals(-1, cache.find(3, 4),
        "the generation bump hides the previous tile's samples");
    final int index = cache.store(3, 4, null, 0);
    assertNull(cache.primAt(index),
        "the old primitive reference was dropped, not retained");
  }

  @Test
  public void growsToLargerTilesAndShrinksBack() {
    SampleCache cache = SampleCache.begin(4, 4);
    cache.store(3, 3, null, 0);
    cache = SampleCache.begin(200, 200);
    assertEquals(-1, cache.find(3, 3));
    final int index = cache.store(199, 199, null, 0);
    assertEquals(index, cache.find(199, 199));
    cache = SampleCache.begin(4, 4);
    assertEquals(-1, cache.find(3, 3),
        "a smaller tile after a larger one starts clean too");
    cache.store(3, 3, null, 0);
    assertEquals(15, cache.find(3, 3));
  }

  @Test
  public void outOfBoundsSampleUsesOverflowSlot() {
    final SampleCache cache = SampleCache.begin(8, 8);
    assertEquals(-1, cache.find(0, 8));
    assertEquals(-1, cache.find(-1, 0));
    final Primitive prim = new RTSphere(0, 0, 0, 10, 0xFFFFFF);
    final int index = cache.store(0, 8, prim, 0xFF778899);
    assertSame(prim, cache.primAt(index));
    assertEquals(0xFF778899, cache.rgbAt(index));
    assertEquals(-1, cache.find(0, 8),
        "the overflow slot is read back once, never found again");
  }

  @Test
  public void restoringACellOverwrites() {
    final SampleCache cache = SampleCache.begin(8, 8);
    cache.store(1, 1, null, 0);
    final Primitive prim = new RTSphere(0, 0, 0, 10, 0xFFFFFF);
    final int index = cache.store(1, 1, prim, 0xFF445566);
    assertEquals(index, cache.find(1, 1));
    assertSame(prim, cache.primAt(index));
    assertEquals(0xFF445566, cache.rgbAt(index));
  }
}
