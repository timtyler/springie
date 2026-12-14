// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import com.springie.context.ContextManager;
import com.springie.elements.clazz.Clazz;
import com.springie.elements.links.Link;
import com.springie.elements.links.LinkTypeFactory;
import com.springie.elements.nodes.Node;
import com.springie.elements.nodes.NodeManager;
import com.springie.elements.nodes.NodeTypeFactory;
import com.springie.geometry.Coords;
import com.springie.geometry.Point3D;
import com.springie.render.RendererDelegator;
import com.springie.render.modules.modern.RendererTileManager;
import com.springie.world.World;
import java.awt.GraphicsEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The occupancy grid in the coarse-to-fine renderer (Tim, 2026-12-13):
 * blocks no element's screen box touches are skipped with zero rays,
 * and the thin-cable perimeter probe is replaced by a grid query. An
 * empty grid must blank even a scene with geometry in it (the skip
 * really happens); a grid marking the geometry must paint it, and
 * paint at least everything the no-grid perimeter-probe render paints
 * (the grid subdivides all-miss marked blocks instead of probing
 * their edges, so it can also catch a feature lying wholly inside a
 * block, which the probe missed).
 */
public class RaytracerOccupancyGridTest {
  private static final int SIZE = 128;

  private static final int BACKGROUND = 0xFF000000;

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

  private boolean saved_show_active_tiles;

  private boolean saved_occupancy_grid;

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
    this.saved_show_active_tiles = RendererTileManager.show_active_tiles;
    this.saved_occupancy_grid = RendererDelegator.raytracer_occupancy_grid;
    RendererDelegator.coarse_to_fine = 32;
    RendererDelegator.pixellation = 1;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.scenic_background = false;
    RendererDelegator.shadows = false;
    RendererTileManager.show_active_tiles = false;
    RendererDelegator.raytracer_occupancy_grid = true;

    this.saved_manager = ContextManager.getNodeManager();
    // Fog is a no-op only with no model loaded; a GUI test earlier in
    // the JVM would otherwise leave it active and move every pixel.
    ContextManager.setNodeManager(null);
  }

  @AfterEach
  public void tearDown() {
    ContextManager.setNodeManager(this.saved_manager);
    RendererDelegator.pixellation = this.saved_pixellation;
    RendererDelegator.antialiasing = this.saved_antialiasing;
    RendererDelegator.scenic_background = this.saved_scenic;
    RendererDelegator.shadows = this.saved_shadows;
    RendererTileManager.show_active_tiles = this.saved_show_active_tiles;
    RendererDelegator.raytracer_occupancy_grid = this.saved_occupancy_grid;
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

  private int[] render(final BVH bvh, final OccupancyGrid grid) {
    final int[] pixels = new int[SIZE * SIZE];
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(), bvh,
        new RTRing[0], pixels, null, grid);
    return pixels;
  }

  private static int nonBackground(final int[] pixels) {
    int count = 0;
    for (int i = 0; i < pixels.length; i++) {
      if (pixels[i] != BACKGROUND) {
        count++;
      }
    }
    return count;
  }

  @Test
  public void emptyGridSkipsEvenRealGeometry() {
    final int[] pixels = render(sphereScene(),
        new OccupancyGrid(SIZE, SIZE));
    assertEquals(0, nonBackground(pixels),
        "an empty grid must skip every block, sphere or no sphere");
  }

  @Test
  public void markedGridPaintsTheSphere() {
    final OccupancyGrid grid = new OccupancyGrid(SIZE, SIZE);
    grid.markBox(40, 40, 88, 88);
    final int[] pixels = render(sphereScene(), grid);
    assertTrue(nonBackground(pixels) > 0, "the sphere must paint");
    assertTrue(pixels[(SIZE / 2) * SIZE + SIZE / 2] != BACKGROUND,
        "the centre pixel is on the sphere");
    assertEquals(BACKGROUND, pixels[0], "the corner stays background");
    assertEquals(BACKGROUND, pixels[SIZE * SIZE - 1],
        "the far corner stays background");
  }

  @Test
  public void gridRenderPaintsAtLeastTheNoGridRender() {
    final BVH bvh = sphereScene();
    final int[] no_grid = render(bvh, null);
    final OccupancyGrid grid = new OccupancyGrid(SIZE, SIZE);
    grid.markBox(40, 40, 88, 88);
    final int[] with_grid = render(bvh, grid);
    assertTrue(nonBackground(no_grid) > 0);
    for (int i = 0; i < no_grid.length; i++) {
      if (no_grid[i] != BACKGROUND) {
        assertTrue(with_grid[i] != BACKGROUND,
            "pixel " + i + " painted without the grid must paint with it");
      }
    }
  }

  @Test
  public void debugSkippedBlocksAreSolidBlack() {
    // "Show rendering details": a grid-skipped block is zero rays and
    // shows solid black -- the black background Tim asked for in this
    // mode (2026-12-13), not the old dark-red debug fill.
    RendererTileManager.show_active_tiles = true;
    final int[] pixels = render(sphereScene(),
        new OccupancyGrid(SIZE, SIZE));
    for (int i = 0; i < pixels.length; i++) {
      assertEquals(0xFF000000, pixels[i], "pixel " + i);
    }
  }

  /**
   * Agreement with the real walk: a model through computeDirtyRects
   * marks the grid, and rendering with that grid paints at least
   * everything the no-grid render paints. Also pins the fallbacks:
   * setting off and degenerate projection both leave the grid null.
   */
  @Test
  public void gridFromComputeDirtyRectsAgreesWithNoGridRender() {
    org.junit.jupiter.api.Assumptions.assumeTrue(
        !GraphicsEnvironment.isHeadless(), "needs a display");
    final int size = 400;
    Coords.x_pixels = size;
    Coords.y_pixels = size;
    Coords.x_pixelso2 = size / 2;
    Coords.y_pixelso2 = size / 2;
    final int saved_divisor = RendererTileManager.divisor;
    final boolean saved_one_big_tile = RendererTileManager.one_big_tile;
    final boolean saved_render_nodes = World.render_nodes;
    final boolean saved_render_links = World.render_links;
    final boolean saved_render_faces = World.render_faces;
    try {
      RendererTileManager.divisor = 100;
      RendererTileManager.one_big_tile = false;
      World.render_nodes = true;
      World.render_links = true;
      World.render_faces = true;

      final NodeManager manager = new NodeManager();
      final Node a = nodeAt(120, 120, size);
      final Node b = nodeAt(300, 260, size);
      manager.element.add(a);
      manager.element.add(b);
      final Link link = new Link(a, b,
          new LinkTypeFactory().getNew(100 << Coords.shift, 50),
          new Clazz(0x654321));
      link.type.radius = 384;
      manager.getLinkManager().element.add(link);

      final ModularRendererRaytraced renderer =
          new ModularRendererRaytraced();
      renderer.buildTiles(size, size, false);
      assertNotNull(renderer.computeDirtyRects(manager));
      final OccupancyGrid grid = renderer.occupancyGrid();
      assertNotNull(grid, "the walk must build the grid");
      assertTrue(grid.markedCellCount() > 0);
      assertTrue(grid.anyMarked(112, 112, 128, 128),
          "the first node's cells are marked");
      assertTrue(!grid.anyMarked(360, 20, 391, 51),
          "far from the model, cells stay unmarked");

      final BVH bvh = new BVH(RayScene.build(manager));
      final int[] no_grid = new int[size * size];
      Raytracer.renderTile(0, 0, size, size, new RayCamera(), bvh,
          new RTRing[0], no_grid, null, null);
      final int[] with_grid = new int[size * size];
      Raytracer.renderTile(0, 0, size, size, new RayCamera(), bvh,
          new RTRing[0], with_grid, null, grid);
      assertTrue(nonBackground(no_grid) > 0);
      for (int i = 0; i < no_grid.length; i++) {
        if (no_grid[i] != BACKGROUND) {
          assertTrue(with_grid[i] != BACKGROUND,
              "pixel " + i + " painted without the grid must paint"
                  + " with it");
        }
      }

      // Setting off: no grid is built, tracing falls back exactly.
      RendererDelegator.raytracer_occupancy_grid = false;
      assertNotNull(renderer.computeDirtyRects(manager));
      assertNull(renderer.occupancyGrid());

      // Degenerate projection: rects and grid both null.
      RendererDelegator.raytracer_occupancy_grid = true;
      a.pos.z = -200000;
      assertNull(renderer.computeDirtyRects(manager));
      assertNull(renderer.occupancyGrid());
    } finally {
      RendererTileManager.divisor = saved_divisor;
      RendererTileManager.one_big_tile = saved_one_big_tile;
      World.render_nodes = saved_render_nodes;
      World.render_links = saved_render_links;
      World.render_faces = saved_render_faces;
    }
  }

  private static Node nodeAt(final int sx, final int sy, final int size) {
    final int half = size / 2;
    final Node node = new Node(new Point3D(
        (half << Coords.shift) + (sx - half) * 192,
        (half << Coords.shift) + (sy - half) * 192, 0),
        42, new NodeTypeFactory());
    node.clazz = new Clazz(0x123456);
    node.type.radius = 5120;
    return node;
  }
}
