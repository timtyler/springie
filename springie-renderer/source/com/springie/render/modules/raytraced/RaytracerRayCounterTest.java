// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import com.springie.context.ContextManager;
import com.springie.elements.nodes.NodeManager;
import com.springie.geometry.Coords;
import com.springie.render.RendererDelegator;
import com.springie.render.modules.modern.RendererTileManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ray counter (Tim, 2026-12-13): HitStats counts every primary
 * ray exactly once at the intersectScene choke point -- coarse
 * samples, min-block traces, pixellated/speckle/AA rays alike --
 * plus the secondary shadow/AO/reflection rays shade() spawns.
 * The headline measurement: the occupancy grid must trace strictly
 * fewer primary rays than the perimeter probe on a sparse scene,
 * and an empty grid must trace none at all.
 */
public class RaytracerRayCounterTest {
  private static final int SIZE = 128;

  private final RaytracerTestState state = new RaytracerTestState();

  private int saved_x_pixels;

  private int saved_y_pixels;

  private int saved_x_pixelso2;

  private int saved_y_pixelso2;

  private int saved_shift_constant_x;

  private int saved_shift_constant_y;

  private int saved_shift_constant_z;

  private int saved_pixellation;

  private int saved_antialiasing;

  private boolean saved_scenic;

  private boolean saved_shadows;

  private boolean saved_soft_shadows;

  private boolean saved_ambient_occlusion;

  private boolean saved_reflections;

  private boolean saved_show_active_tiles;

  private NodeManager saved_manager;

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

    this.saved_pixellation = RendererDelegator.pixellation;
    this.saved_antialiasing = RendererDelegator.antialiasing;
    this.saved_scenic = RendererDelegator.scenic_background;
    this.saved_shadows = RendererDelegator.shadows;
    this.saved_soft_shadows = RendererDelegator.soft_shadows;
    this.saved_ambient_occlusion = RendererDelegator.ambient_occlusion;
    this.saved_reflections = RendererDelegator.reflections_enabled;
    this.saved_show_active_tiles = RendererTileManager.show_active_tiles;
    RendererDelegator.pixellation = 1;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.scenic_background = false;
    RendererDelegator.shadows = false;
    RendererDelegator.soft_shadows = false;
    RendererDelegator.ambient_occlusion = false;
    RendererDelegator.reflections_enabled = false;
    RendererTileManager.show_active_tiles = false;

    this.saved_manager = ContextManager.getNodeManager();
    ContextManager.setNodeManager(null);
  }

  @AfterEach
  public void tearDown() {
    ContextManager.setNodeManager(this.saved_manager);
    RendererDelegator.pixellation = this.saved_pixellation;
    RendererDelegator.antialiasing = this.saved_antialiasing;
    RendererDelegator.scenic_background = this.saved_scenic;
    RendererDelegator.shadows = this.saved_shadows;
    RendererDelegator.soft_shadows = this.saved_soft_shadows;
    RendererDelegator.ambient_occlusion = this.saved_ambient_occlusion;
    RendererDelegator.reflections_enabled = this.saved_reflections;
    RendererTileManager.show_active_tiles = this.saved_show_active_tiles;
    Coords.x_pixels = this.saved_x_pixels;
    Coords.y_pixels = this.saved_y_pixels;
    Coords.x_pixelso2 = this.saved_x_pixelso2;
    Coords.y_pixelso2 = this.saved_y_pixelso2;
    Coords.shift_constant_x = this.saved_shift_constant_x;
    Coords.shift_constant_y = this.saved_shift_constant_y;
    Coords.shift_constant_z = this.saved_shift_constant_z;
    this.state.restore();
  }

  /** A sphere centred on the centre pixel's ray, ~20 pixels across. */
  private BVH sphereScene() {
    final RayCamera camera = new RayCamera();
    final Ray ray = new Ray();
    camera.makeRay(SIZE / 2, SIZE / 2, ray);
    final double t = 300000.0;
    final Primitive[] primitives = new Primitive[] {
        new RTSphere(ray.ox + ray.dx * t, ray.oy + ray.dy * t,
            ray.oz + ray.dz * t, 6000.0, 0xFFFFFF), };
    return new BVH(primitives);
  }

  private Raytracer.HitStats render(final BVH bvh,
      final OccupancyGrid grid) {
    final int[] pixels = new int[SIZE * SIZE];
    final Raytracer.HitStats stats = new Raytracer.HitStats();
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(), bvh,
        new RTRing[0], pixels, stats, grid);
    return stats;
  }

  @Test
  public void coarseOffTracesEveryPixelExactlyOnce() {
    // RaytracerTestState pins coarse-to-fine off, aa 1x1: the exact
    // path fires one primary ray per pixel, no more, no fewer.
    final Raytracer.HitStats stats = render(sphereScene(), null);
    assertEquals((long) SIZE * SIZE, stats.primary_rays);
    assertTrue(stats.primary_hits > 0, "the sphere must be hit");
    assertTrue(stats.primary_hits < stats.primary_rays,
        "most of the tile is blank and must miss");
    assertEquals(0, stats.secondary_rays,
        "no shadows/AO/reflections, no secondary rays");
  }

  @Test
  public void emptySceneMissesEverything() {
    final Raytracer.HitStats stats =
        render(new BVH(new Primitive[0]), null);
    assertEquals((long) SIZE * SIZE, stats.primary_rays);
    assertEquals(0, stats.primary_hits);
  }

  @Test
  public void emptyGridTracesNoRaysAtAll() {
    RendererDelegator.coarse_to_fine = 32;
    final Raytracer.HitStats stats = render(sphereScene(),
        new OccupancyGrid(SIZE, SIZE));
    assertEquals(0, stats.primary_rays,
        "a proved-blank tile must fire zero rays");
    assertEquals(0, stats.primary_hits);
    assertEquals(0, stats.secondary_rays);
  }

  @Test
  public void gridTracesFewerRaysThanPerimeterProbe() {
    // The headline measurement: a small sphere in a big blank tile.
    // The perimeter probe traces the whole edge of every blank
    // 32x32 block; the grid skips proved-blank blocks outright.
    RendererDelegator.coarse_to_fine = 32;
    final BVH bvh = sphereScene();
    final Raytracer.HitStats probe = render(bvh, null);
    final OccupancyGrid grid = new OccupancyGrid(SIZE, SIZE);
    grid.markBox(40, 40, 88, 88);
    final Raytracer.HitStats gridded = render(bvh, grid);
    assertTrue(probe.primary_rays > 0);
    assertTrue(gridded.primary_rays > 0, "the sphere still traces");
    assertTrue(gridded.primary_hits > 0, "and still hits");
    assertTrue(gridded.primary_rays < probe.primary_rays,
        "grid " + gridded.primary_rays + " rays must beat probe "
            + probe.primary_rays);
  }

  @Test
  public void vetoedSamplesFireNoRays() {
    // Per-point grid veto (Tim, 2026-12-13): one marked 8x8 cell in
    // an empty scene. Every sample point outside that cell is a
    // proved miss and must not fire; the min-block traces inside it
    // cover all 64 of its pixels exactly once (dedup), so the tile
    // fires exactly 64 primary rays, all misses, all background.
    RendererDelegator.coarse_to_fine = 32;
    final OccupancyGrid grid = new OccupancyGrid(SIZE, SIZE);
    grid.markBox(64, 64, 71, 71);
    final int[] pixels = new int[SIZE * SIZE];
    final Raytracer.HitStats stats = new Raytracer.HitStats();
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(),
        new BVH(new Primitive[0]), new RTRing[0], pixels, stats, grid);
    assertEquals(64, stats.primary_rays,
        "only the marked cell's pixels may fire rays");
    assertEquals(0, stats.primary_hits);
    for (int i = 0; i < pixels.length; i++) {
      assertEquals(0xFF000000, pixels[i], "pixel " + i);
    }
  }

  @Test
  public void dedupTracesEachPointOnce() {
    // Sample-cache dedup (Tim, 2026-12-13): coarse 4x4 blocks over
    // an empty scene with every cell marked, so no block is skipped
    // or vetoed and every all-miss block falls through to a full
    // 16-cell trace. Without dedup each block would also retrace
    // its 4 uniformity corners (20 rays per block); with it, each
    // pixel point fires exactly once.
    RendererDelegator.coarse_to_fine = 4;
    final OccupancyGrid grid = new OccupancyGrid(SIZE, SIZE);
    grid.markBox(0, 0, SIZE - 1, SIZE - 1);
    final Raytracer.HitStats stats =
        render(new BVH(new Primitive[0]), grid);
    assertEquals((long) SIZE * SIZE, stats.primary_rays,
        "each distinct sample point costs at most one ray per tile");
    assertEquals(0, stats.primary_hits);
  }

  @Test
  public void shadowsSpawnCountedSecondaryRays() {
    final BVH bvh = sphereScene();
    final Raytracer.HitStats lit = render(bvh, null);
    assertEquals(0, lit.secondary_rays);
    RendererDelegator.shadows = true;
    final Raytracer.HitStats shadowed = render(bvh, null);
    assertEquals(lit.primary_rays, shadowed.primary_rays,
        "shadows must not change the primary count");
    assertTrue(shadowed.secondary_rays > 0,
        "shadow rays must be counted as secondary");
  }
}
