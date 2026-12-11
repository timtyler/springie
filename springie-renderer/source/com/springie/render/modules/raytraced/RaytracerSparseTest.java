// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import com.springie.context.ContextManager;
import com.springie.elements.DeepObjectColourCalculator;
import com.springie.elements.nodes.NodeManager;
import com.springie.geometry.Coords;
import com.springie.render.RendererDelegator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Speckle (RendererDelegator.speckle, Tim, 2026-12-11): the ray
 * tracer, except only a random fraction of the pixels are traced and
 * the rest stay background -- faster but fainter, a speckle effect.
 * The fraction comes from the pixellation (granularity) setting:
 * Sparse traces each pixel with probability 1 / (pixellation + 1),
 * so 1x1 traces 1 in 2, 2x2 traces 1 in 3, 3x3 traces 1 in 4, and so
 * on; Very Sparse halves that. Solid traces every pixel. The traced
 * subset is re-chosen every frame, so the speckle shimmers instead
 * of sitting on a fixed grid. Speckle applies to both ray-traced
 * renderers (quality and fast lighting alike).
 */
public class RaytracerSparseTest {
  private final RaytracerTestState state = new RaytracerTestState();

  private static final int SIZE = 200;

  private static final int CENTRE_X = 140;

  private static final int CENTRE_Y = 100;

  private int saved_x_pixels;

  private int saved_y_pixels;

  private int saved_x_pixelso2;

  private int saved_y_pixelso2;

  private int saved_shift_constant_x;

  private int saved_shift_constant_y;

  private int saved_shift_constant_z;

  private NodeManager saved_manager;

  private boolean saved_depth_is_relative;

  private int saved_antialiasing;

  private int saved_pixellation;

  private int saved_speckle;

  private boolean saved_simple_lighting;

  private int saved_glossiness;

  private boolean saved_shadows;

  private int saved_specular;

  @BeforeEach
  public void setUp() {
    this.state.pin();
    this.saved_x_pixels = Coords.x_pixels;
    this.saved_y_pixels = Coords.y_pixels;
    this.saved_x_pixelso2 = Coords.x_pixelso2;
    this.saved_y_pixelso2 = Coords.y_pixelso2;
    this.saved_shift_constant_x = Coords.shift_constant_x;
    this.saved_shift_constant_y = Coords.shift_constant_y;
    this.saved_shift_constant_z = Coords.shift_constant_z;

    Coords.x_pixels = SIZE;
    Coords.y_pixels = SIZE;
    Coords.x_pixelso2 = SIZE / 2;
    Coords.y_pixelso2 = SIZE / 2;
    Coords.shift_constant_x = 0;
    Coords.shift_constant_y = 0;
    Coords.shift_constant_z = 192;

    // Fog.applyFog is a no-op only with no model loaded.
    this.saved_manager = ContextManager.getNodeManager();
    ContextManager.setNodeManager(null);
    this.saved_depth_is_relative =
        DeepObjectColourCalculator.depth_is_relative;
    DeepObjectColourCalculator.depth_is_relative = false;

    // Deterministic smooth shading: no sheen, no shadows, no sparkle.
    this.saved_glossiness = RendererDelegator.glossiness;
    this.saved_shadows = RendererDelegator.shadows;
    this.saved_specular = RendererDelegator.specular;
    RendererDelegator.glossiness = 0;
    RendererDelegator.shadows = false;
    RendererDelegator.specular = 0;

    this.saved_antialiasing = RendererDelegator.antialiasing;
    this.saved_pixellation = RendererDelegator.pixellation;
    this.saved_speckle = RendererDelegator.speckle;
    this.saved_simple_lighting = RendererDelegator.simple_lighting;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.pixellation = 1;
    RendererDelegator.speckle = RendererDelegator.SPECKLE_SPARSE;
    RendererDelegator.simple_lighting = false;
  }

  @AfterEach
  public void tearDown() {
    Coords.x_pixels = this.saved_x_pixels;
    Coords.y_pixels = this.saved_y_pixels;
    Coords.x_pixelso2 = this.saved_x_pixelso2;
    Coords.y_pixelso2 = this.saved_y_pixelso2;
    Coords.shift_constant_x = this.saved_shift_constant_x;
    Coords.shift_constant_y = this.saved_shift_constant_y;
    Coords.shift_constant_z = this.saved_shift_constant_z;
    ContextManager.setNodeManager(this.saved_manager);
    DeepObjectColourCalculator.depth_is_relative = this.saved_depth_is_relative;
    RendererDelegator.glossiness = this.saved_glossiness;
    RendererDelegator.shadows = this.saved_shadows;
    RendererDelegator.specular = this.saved_specular;
    RendererDelegator.antialiasing = this.saved_antialiasing;
    RendererDelegator.pixellation = this.saved_pixellation;
    RendererDelegator.speckle = this.saved_speckle;
    RendererDelegator.simple_lighting = this.saved_simple_lighting;
    this.state.restore();
  }

  /**
   * One large white sphere; pixel radius ~= world_radius / divisor.
   */
  private BVH sphereScene() {
    final double radius = 60.0 * 192;
    final Primitive[] primitives = new Primitive[] { new RTSphere(
        CENTRE_X << Coords.shift, CENTRE_Y << Coords.shift, 0.0, radius,
        0xFFFFFF) };
    return new BVH(primitives);
  }

  private int[] renderSpeckle(final int px, final int aa, final int speckle) {
    RendererDelegator.pixellation = px;
    RendererDelegator.antialiasing = aa;
    RendererDelegator.speckle = speckle;
    final int[] pixels = new int[SIZE * SIZE];
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(), sphereScene(),
        pixels);
    return pixels;
  }

  private int[] renderSparse(final int px, final int aa) {
    return renderSpeckle(px, aa, RendererDelegator.SPECKLE_SPARSE);
  }

  private int[] renderPlain() {
    RendererDelegator.pixellation = 1;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.speckle = RendererDelegator.SPECKLE_SOLID;
    final int[] pixels = new int[SIZE * SIZE];
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(), sphereScene(),
        pixels);
    return pixels;
  }

  private static int backgroundRgb() {
    return 0xFF000000 | RendererDelegator.color_background_number;
  }

  private static int countNonBackground(final int[] pixels) {
    final int bg = backgroundRgb();
    int count = 0;
    for (int i = 0; i < pixels.length; i++) {
      if (pixels[i] != bg) {
        count++;
      }
    }
    return count;
  }

  /**
   * Every painted pixel carries exactly the full trace's shade, and
   * every other pixel is background -- whatever the random subset
   * happened to be, no pixel is invented and none is replicated.
   */
  private static void assertSubsetOfPlain(final int[] plain, final int[] sparse) {
    final int bg = backgroundRgb();
    for (int i = 0; i < plain.length; i++) {
      if (sparse[i] == bg) {
        continue;
      }
      assertEquals(plain[i], sparse[i],
          "painted pixel differed from the full trace at " + i);
    }
  }

  @Test
  public void pixellationOneTracesAboutOnePixelInTwo() {
    final int[] plain = renderPlain();
    final int[] sparse = renderSparse(1, 1);
    assertSubsetOfPlain(plain, sparse);

    final int plain_hits = countNonBackground(plain);
    final int sparse_hits = countNonBackground(sparse);
    assertTrue(plain_hits > 0, "sphere scene should hit some pixels");
    // ~11,000 hit pixels, so the binomial scatter around 1/2 is a
    // few percent; these bounds are far wider than that.
    assertTrue(sparse_hits > plain_hits / 6,
        "sparse painted too few pixels: " + sparse_hits + " of " + plain_hits);
    assertTrue(sparse_hits < plain_hits * 3 / 4,
        "sparse painted too many pixels: " + sparse_hits + " of " + plain_hits);
  }

  @Test
  public void pixellationTwoTracesAboutOnePixelInThree() {
    final int[] plain = renderPlain();
    final int[] sparse = renderSparse(2, 1);
    assertSubsetOfPlain(plain, sparse);

    final int plain_hits = countNonBackground(plain);
    final int sparse_hits = countNonBackground(sparse);
    assertTrue(sparse_hits > plain_hits / 9,
        "sparse painted too few pixels: " + sparse_hits + " of " + plain_hits);
    assertTrue(sparse_hits < plain_hits / 2,
        "sparse painted too many pixels: " + sparse_hits + " of " + plain_hits);
  }

  @Test
  public void pixellationThreeTracesAboutOnePixelInFour() {
    final int[] plain = renderPlain();
    final int[] sparse = renderSparse(3, 1);
    assertSubsetOfPlain(plain, sparse);

    final int plain_hits = countNonBackground(plain);
    final int sparse_hits = countNonBackground(sparse);
    assertTrue(sparse_hits > plain_hits / 12,
        "sparse painted too few pixels: " + sparse_hits + " of " + plain_hits);
    assertTrue(sparse_hits < plain_hits / 2,
        "sparse painted too many pixels: " + sparse_hits + " of " + plain_hits);
  }

  @Test
  public void verySparseTracesAboutOnePixelInFour() {
    final int[] plain = renderPlain();
    final int[] sparse = renderSpeckle(1, 1,
        RendererDelegator.SPECKLE_VERY_SPARSE);
    assertSubsetOfPlain(plain, sparse);

    final int plain_hits = countNonBackground(plain);
    final int sparse_hits = countNonBackground(sparse);
    assertTrue(plain_hits > 0, "sphere scene should hit some pixels");
    // ~11,000 hit pixels, so the binomial scatter around 1/4 is a
    // few percent; these bounds are far wider than that.
    assertTrue(sparse_hits > plain_hits / 12,
        "very sparse painted too few pixels: " + sparse_hits + " of "
            + plain_hits);
    assertTrue(sparse_hits < plain_hits / 2,
        "very sparse painted too many pixels: " + sparse_hits + " of "
            + plain_hits);
  }

  @Test
  public void solidTracesEveryPixel() {
    // Solid is the old quality renderer exactly: the same pixels,
    // the same shades, bit for bit.
    final int[] plain = renderPlain();
    final int[] solid = renderSpeckle(1, 1, RendererDelegator.SPECKLE_SOLID);
    assertEquals(plain.length, solid.length);
    for (int i = 0; i < plain.length; i++) {
      assertEquals(plain[i], solid[i], "solid differed at " + i);
    }
  }

  @Test
  public void sparseAppliesInFastModeToo() {
    // Speckle is orthogonal to the lighting path: the fast renderer
    // speckles just like the quality one.
    RendererDelegator.simple_lighting = true;
    final int[] plain = renderPlain();
    final int[] sparse = renderSparse(1, 1);
    RendererDelegator.simple_lighting = false;
    assertSubsetOfPlain(plain, sparse);
    final int plain_hits = countNonBackground(plain);
    final int sparse_hits = countNonBackground(sparse);
    assertTrue(plain_hits > 0, "sphere scene should hit some pixels");
    assertTrue(sparse_hits > plain_hits / 6,
        "sparse painted too few pixels: " + sparse_hits + " of "
            + plain_hits);
    assertTrue(sparse_hits < plain_hits * 3 / 4,
        "sparse painted too many pixels: " + sparse_hits + " of "
            + plain_hits);
  }

  @Test
  public void sparseIsFainterThanTheFullTrace() {
    final int plain_hits = countNonBackground(renderPlain());
    final int sparse_hits = countNonBackground(renderSparse(2, 1));
    assertTrue(plain_hits > 0, "sphere scene should hit some pixels");
    assertTrue(sparse_hits > 0, "sparse scene should hit some pixels");
    assertTrue(sparse_hits < plain_hits,
        "sparse should paint fewer pixels than the full trace: "
            + sparse_hits + " vs " + plain_hits);
  }

  @Test
  public void theTracedSubsetIsRechosenEveryRender() {
    // Two renders of the same scene: the speckle must shimmer, not
    // sit on a fixed subset. With ~11,000 hit pixels an identical
    // second draw is effectively impossible.
    final int[] first = renderSparse(2, 1);
    final int[] second = renderSparse(2, 1);
    boolean differed = false;
    for (int i = 0; i < first.length; i++) {
      if (first[i] != second[i]) {
        differed = true;
        break;
      }
    }
    assertTrue(differed, "two sparse renders must not pick the same pixels");
    // And neither render invents a pixel.
    assertSubsetOfPlain(renderPlain(), first);
    assertSubsetOfPlain(renderPlain(), second);
  }

  @Test
  public void tileRenderPaintsOnlyTrueShades() {
    // Tile origin anywhere: every painted tile pixel carries the
    // full-frame shade at those screen coordinates.
    final int[] plain = renderPlain();

    RendererDelegator.pixellation = 1;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.speckle = RendererDelegator.SPECKLE_SPARSE;
    // Tile overlapping the sphere (centre 140,100, radius ~60).
    final int tile_x = 100;
    final int tile_y = 60;
    final int tile_w = 60;
    final int tile_h = 60;
    final int[] tile = new int[tile_w * tile_h];
    Raytracer.renderTile(tile_x, tile_y, tile_w, tile_h, new RayCamera(),
        sphereScene(), tile);

    final int bg = backgroundRgb();
    int painted = 0;
    for (int y = 0; y < tile_h; y++) {
      for (int x = 0; x < tile_w; x++) {
        final int rgb = tile[y * tile_w + x];
        if (rgb == bg) {
          continue;
        }
        painted++;
        assertEquals(plain[(tile_y + y) * SIZE + tile_x + x], rgb,
            "tile pixel differed at " + x + "," + y);
      }
    }
    assertTrue(painted > 0, "tile should paint some pixels");
  }

  @Test
  public void hitStatsCoverOnlyPaintedPixels() {
    RendererDelegator.pixellation = 1;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.speckle = RendererDelegator.SPECKLE_SPARSE;
    final int[] pixels = new int[SIZE * SIZE];
    final Raytracer.HitStats stats = new Raytracer.HitStats();
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(), sphereScene(),
        pixels, stats);

    final int bg = backgroundRgb();
    int expected_hits = 0;
    int exp_min_x = SIZE;
    int exp_min_y = SIZE;
    int exp_max_x = -1;
    int exp_max_y = -1;
    for (int y = 0; y < SIZE; y++) {
      for (int x = 0; x < SIZE; x++) {
        if (pixels[y * SIZE + x] != bg) {
          expected_hits++;
          exp_min_x = Math.min(exp_min_x, x);
          exp_min_y = Math.min(exp_min_y, y);
          exp_max_x = Math.max(exp_max_x, x);
          exp_max_y = Math.max(exp_max_y, y);
        }
      }
    }
    assertEquals(expected_hits, stats.hits);
    assertEquals(exp_min_x, stats.min_x);
    assertEquals(exp_min_y, stats.min_y);
    assertEquals(exp_max_x, stats.max_x);
    assertEquals(exp_max_y, stats.max_y);
  }
}
