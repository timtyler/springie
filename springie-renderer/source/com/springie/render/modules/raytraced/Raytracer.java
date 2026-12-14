// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import com.springie.geometry.Coords;
import com.springie.geometry.Vector3D;
import com.springie.render.RendererDelegator;
import com.springie.render.ScenicBackground;
import com.springie.render.modules.modern.Light;
import com.springie.render.modules.modern.LightSource;
import com.springie.render.modules.modern.RendererTileManager;
import java.awt.image.BufferedImage;

/**
 * Renders one bin tile, pixel by pixel. One primary ray per pixel, plus
 * optional shadow rays; specular highlights and the glossy sheen are pure
 * shading math, no extra rays.
 *
 * <p>Lighting shares the default renderer's configuration
 * (LightSource.source_1) and its feel: brightness runs from half to full
 * with |normal . light|, so nothing ever goes fully black.
 */
final class Raytracer {
  private static final double LIGHT_X;

  private static final double LIGHT_Y;

  private static final double LIGHT_Z;

  /** RGB lights (Tim, 2026-10-03): normalized directions. */
  private static final double RED_X, RED_Y, RED_Z;
  private static final double GREEN_X, GREEN_Y, GREEN_Z;
  private static final double BLUE_X, BLUE_Y, BLUE_Z;

  /** Point light positions: use LightSource.lights (N lights, Tim, 2026-10-04). */

  /**
   * Test hook: when true, updateLightPositions() does not overwrite the
   * cached light positions, letting tests position lights manually.
   */
  static boolean freeze_lights = false;

  /** Distance falloff constant: intensity = 1/(1+(d/K)^2). */
  private static final double LIGHT_FALLOFF_K = 5120000.0;

  /**
   * RGB light brightness boost (Tim, 2026-10-03): the three colored
   * lights together should match the old white light's punch.
   */
  private static final double LIGHT_BRIGHTNESS = 4.0;

  /**
   * Ambient light base (Tim, 2026-10-03): from the Ambient light slider.
   * 50% = 96, matching the old hardcoded ambient.
   */
  private static int ambientBase() {
    return (int) (384.0 * RendererDelegator.ambient_light_pct / 100.0);
  }

  static {
    final Vector3D source = LightSource.source_1;
    final double length = Math.sqrt(source.x * source.x + source.y * source.y
        + source.z * source.z);
    LIGHT_X = source.x / length;
    LIGHT_Y = source.y / length;
    LIGHT_Z = source.z / length;

    // RGB lights: normalize each.
    final Vector3D red = LightSource.source_red;
    final double red_len = Math.sqrt(red.x * red.x + red.y * red.y + red.z * red.z);
    RED_X = red.x / red_len;
    RED_Y = red.y / red_len;
    RED_Z = red.z / red_len;
    final Vector3D green = LightSource.source_green;
    final double green_len = Math.sqrt(green.x * green.x + green.y * green.y + green.z * green.z);
    GREEN_X = green.x / green_len;
    GREEN_Y = green.y / green_len;
    GREEN_Z = green.z / green_len;
    final Vector3D blue = LightSource.source_blue;
    final double blue_len = Math.sqrt(blue.x * blue.x + blue.y * blue.y + blue.z * blue.z);
    BLUE_X = blue.x / blue_len;
    BLUE_Y = blue.y / blue_len;
    BLUE_Z = blue.z / blue_len;

    // Point light positions are viewport-dependent; set by
    // updateLightPositions() at the start of each tile render.
    // (Tim, 2026-10-03)
  }

  /**
   * Positions the RGB point lights based on the viewport dimensions
   * (Tim, 2026-10-03): near the top of the frame, equally spaced
   * across the width. Called at the start of each tile render.
   */
  private static void updateLightPositions() {
    if (freeze_lights) {
      return;
    }
    LightSource.updateForViewport(Coords.x_pixelso2, Coords.y_pixelso2);
  }

  /**
   * Gets light i from the live list, or null if there is no light i
   * (2026-11-17). The lights are a static feature of the scene, read
   * directly with no lock and no copy: the list is copy-on-write, so
   * a UI-thread add/remove swaps in a new backing array rather than
   * disturbing a read in progress, and the Light fields are volatile.
   * The one race left is a remove landing between a caller's count
   * check and this read; the resulting out-of-range is caught and
   * reported as "no such light", which callers already treat as 0.
   * Any transient difference while a light is dragged is acceptable.
   */
  private static Light lightAt(final int i) {
    try {
      return LightSource.lights.get(i);
    } catch (final IndexOutOfBoundsException e) {
      // No light i (any more): the caller treats null as 0.
      return null;
    }
  }

  /** Gets light i's world X, or 0 if i is out of range (N lights, Tim, 2026-10-04). */
  private static double lightPx(final int i) {
    // No positioned lights when colored lighting is off (Tim, 2026-10-14).
    if (!LightSource.colored_lighting) {
      return 0.0;
    }
    final Light light = lightAt(i);
    if (light != null) {
      return light.px;
    }
    return 0.0;
  }

  /** Gets light i's world Y, or 0 if out of range. */
  private static double lightPy(final int i) {
    if (!LightSource.colored_lighting) {
      return 0.0;
    }
    final Light light = lightAt(i);
    if (light != null) {
      return light.py;
    }
    return 0.0;
  }

  /** Gets light i's world Z, or 0 if out of range. */
  private static double lightPz(final int i) {
    if (!LightSource.colored_lighting) {
      return 0.0;
    }
    final Light light = lightAt(i);
    if (light != null) {
      return light.pz;
    }
    return 0.0;
  }

  /** Gets light i's intensity %, or 0 if out of range. */
  private static int lightPct(final int i) {
    final Light light = lightAt(i);
    if (light != null) {
      return light.intensity_pct;
    }
    return 0;
  }

  /** Gets light i's colour, or 0 if out of range. */
  private static int lightColour(final int i) {
    final Light light = lightAt(i);
    if (light != null) {
      return light.colour;
    }
    return 0;
  }

  /** Gets the number of lights. */
  private static int lightCount() {
    return LightSource.lights.size();
  }

  /**
   * How many lights shade() uses (Tim, 2026-12-11): every light in
   * LightSource.lights when the "All lights in ray tracer" setting is
   * on, else the first four, the old hard-coded behaviour.
   */
  private static int effectiveLightCount() {
    final int n_lights = lightCount();
    if (!RendererDelegator.raytracer_all_lights && n_lights > 4) {
      return 4;
    }
    return n_lights;
  }

  private Raytracer() {
    // ...
  }

  static void renderTile(final int x0, final int y0, final int width, final int height,
      RayCamera camera, final BVH bvh, final int[] pixels) {
    renderTile(x0, y0, width, height, camera, bvh, pixels, null);
  }

  /**
   * Per-tile hit statistics: which pixels hit geometry, for the
   * "show active bins" overlay. Coordinates are tile-local; the caller
   * adds the tile origin to get screen coordinates. A null stats
   * argument disables tracking.
   */
  static final class HitStats {
    int hits;

    // Ray counter (Tim, 2026-12-13): primary rays traced for this
    // tile and how many hit geometry (misses = primary_rays -
    // primary_hits), plus secondary rays (shadow, ambient occlusion
    // and reflection) spawned while shading. Per-tile, summed by the
    // renderer at publish; a few long increments per ray, no
    // allocation and no synchronization in the per-ray path.
    long primary_rays;

    long primary_hits;

    long secondary_rays;

    int min_x = Integer.MAX_VALUE;

    int min_y = Integer.MAX_VALUE;

    int max_x = Integer.MIN_VALUE;

    int max_y = Integer.MIN_VALUE;

    void add(final int x, final int y) {
      this.hits++;
      if (x < this.min_x) {
        this.min_x = x;
      }
      if (x > this.max_x) {
        this.max_x = x;
      }
      if (y < this.min_y) {
        this.min_y = y;
      }
      if (y > this.max_y) {
        this.max_y = y;
      }
    }
  }

  static void renderTile(final int x0, final int y0, final int width, final int height,
      RayCamera camera, final BVH bvh, final int[] pixels, final HitStats stats) {
    renderTile(x0, y0, width, height, camera, bvh, NO_RINGS, pixels,
        stats);
  }

  /**
   * The selection rings live outside the BVH (they never cast shadows),
   * so they ride along as a side array; when nothing is selected it is
   * empty and the per-ray cost is a single length check.
   */
  private static final RTRing[] NO_RINGS = new RTRing[0];

  /**
   * The closest hit across the BVH scene and the selection rings. The
   * rings live outside the BVH so they can never cast shadows; the
   * shared Hit keeps whichever is closer.
   */
  private static boolean intersectScene(final Ray ray, final Hit hit, final BVH bvh,
      RTRing[] rings, final int[] stack, final HitStats stats) {
    boolean struck = bvh.intersect(ray, hit, stack);
    for (int i = 0; i < rings.length; i++) {
      if (rings[i].intersect(ray, hit)) {
        struck = true;
      }
    }
    // The ray counter's choke point: every primary ray (coarse
    // samples, min-block, pixellated, speckle, flood-fill seeds and
    // AA sub-rays) passes through here exactly once. The selection
    // rings above are tests along the same ray, not extra rays.
    if (stats != null) {
      stats.primary_rays++;
      if (struck) {
        stats.primary_hits++;
      }
    }
    return struck;
  }

  static void renderTile(final int x0, final int y0, final int width, final int height,
      RayCamera camera, final BVH bvh, final RTRing[] rings, final int[] pixels,
      HitStats stats) {
    renderTile(x0, y0, width, height, camera, bvh, rings, pixels, stats,
        null);
  }

  /**
   * As above, with an occupancy grid (Tim, 2026-12-13): blocks no
   * element's screen box touches are skipped with zero rays, and the
   * thin-cable perimeter probe is replaced by a grid query. A null
   * grid is the old behaviour exactly. Only the coarse-to-fine path
   * consults the grid; speckle, pixellated and coarse-off tiles trace
   * as before.
   */
  static void renderTile(final int x0, final int y0, final int width, final int height,
      RayCamera camera, final BVH bvh, final RTRing[] rings, final int[] pixels,
      HitStats stats, final OccupancyGrid grid) {
    // Position the RGB lights for the current viewport (Tim, 2026-10-03).
    updateLightPositions();
    final Ray ray = new Ray();
    final Hit hit = new Hit();
    final int[] stack = new int[64];
    // One reusable jitter source per tile: reseeded per pixel with the
    // same seed the per-pixel Random used, so the sub-pixel rays are
    // bit-identical with none of the allocation.
    final JitterRandom jitter = new JitterRandom();
    // Scratch shadow-query instances, reused across the tile's pixels:
    // one tile is rendered by one worker thread, so these are thread-local
    // by construction.
    final Ray shadow_ray = new Ray();
    final Hit shadow_hit = new Hit();
    // Read live, once per tile: the user can recolour the background
    // mid-session (Colours > General > Background). The background
    // number is already in 0xRRGGBB packing.
    final int background_rgb =
        0xFF000000 | RendererDelegator.color_background_number;
    // The scenic grass/sky texture, or null for the flat colour above.
    // Sized to the full canvas; tile pixels address it directly.
    final BufferedImage scenic = RendererDelegator.scenic_background
        && Coords.x_pixels > 0 && Coords.y_pixels > 0
            ? ScenicBackground.imageFor(Coords.x_pixels, Coords.y_pixels)
            : null;
    // Anti-aliasing: an aa-by-aa grid of sub-pixel rays per pixel,
    // box-filtered. 1x1 is the historical single-ray path, untouched.
    final int aa = RendererDelegator.antialiasing;
    // Pixellation: one shade per px-by-px screen block, replicated
    // across the block. With anti-aliasing off the representative ray
    // goes through the block's top-left pixel, so the pixellated image
    // is exactly the 1x1 image subsampled and replicated; with
    // anti-aliasing on the sub-pixel rays spread across the whole
    // block, resolving each coarse pixel.
    final int px = RendererDelegator.pixellation;
    if (RendererDelegator.speckle != RendererDelegator.SPECKLE_SOLID) {
      // Speckle (Tim, 2026-12-11): the ray tracer, but only a
      // fraction of the pixels are traced -- the rest stay
      // background, so the picture is faster but fainter. Bypasses
      // coarse-to-fine and pixellation replication entirely.
      // Very Sparse traces half as many pixels again as Sparse.
      renderTileSparse(x0, y0, width, height, camera, bvh, rings,
          pixels, stats, scenic, background_rgb, aa,
          RendererDelegator.speckle == RendererDelegator.SPECKLE_VERY_SPARSE
              ? 2 : 1);
      return;
    }
    if (RendererDelegator.coarse_to_fine <= 0) {
      // Coarse-to-fine "Off": trace every pixel (or pixellation
      // block) exactly, with no block fills. Without this branch Off
      // reached the coarse loop with a step of 0 and hung the render
      // (Tim, 2026-11-08: found by the raytracer tests).
      renderTilePixellated(x0, y0, width, height, camera, bvh, rings,
          pixels, stats, scenic, background_rgb, px, aa);
      return;
    }
    if (px > 1) {
      if (RendererDelegator.simple_lighting
          && RendererDelegator.coarse_to_fine > 0) {
        // Coarse-to-fine on the pixellated grid (Tim, 2026-10-04).
        renderTileCoarseToFine(x0, y0, width, height, camera, bvh, rings,
            pixels, stats, scenic, background_rgb, ray, hit, stack,
            shadow_ray, shadow_hit, jitter, aa, px, grid);
      } else {
        renderTilePixellated(x0, y0, width, height, camera, bvh, rings,
            pixels, stats, scenic, background_rgb, px, aa);
      }
      return;
    }
    if (aa <= 1) {
      renderTileCoarseToFine(x0, y0, width, height, camera, bvh, rings,
          pixels, stats, scenic, background_rgb, ray, hit, stack,
          shadow_ray, shadow_hit, jitter, aa, px, grid);
      return;
    }
    renderTileCoarseToFine(x0, y0, width, height, camera, bvh, rings,
        pixels, stats, scenic, background_rgb, ray, hit, stack,
        shadow_ray, shadow_hit, jitter, aa, px, grid);
  }

  /**
   * Flood-fill tile rendering (Tim, 2026-10-03): the tile is blanked
   * with the background first, then 8 random seed pixels are
   * ray-traced. A seed that hits the model pushes its 4-neighbours
   * onto a stack; the fill spreads through hits until it reaches
   * background (the model's edge). Pixels never reached cost no rays.
   * The fill stays inside the tile; 4-connectivity.
   */
  /**
   * Tries a phase of seed points for the flood fill. Each seed is traced;
   * hits push their 4-neighbours. Returns the updated stack top.
   * (Tim, 2026-10-03: multi-phase seeds to avoid missing content.)
   */
  private static int seedPhase(final int x0, final int y0, final int width,
      final int height, final RayCamera camera, final BVH bvh,
      final RTRing[] rings, final int[] pixels, final HitStats stats,
      final BufferedImage scenic, final int background_rgb, final Ray ray,
      final Hit hit, final int[] stack, final Ray shadow_ray,
      final Hit shadow_hit, final JitterRandom jitter, final int aa,
      final boolean[] visited, final int[] flood, int top,
      final int[] grid_x, final int[] grid_y, final int grid_w,
      final int grid_h) {
    int stack_top = top;
    for (int s = 0; s < grid_x.length; s++) {
      final int cx = grid_x[s];
      final int cy = grid_y[s];
      final int sx;
      final int sy;
      if (grid_w == 2 && grid_h == 2 && grid_x.length == 5) {
        // Phase 2: corners + center. Map 0->0, 1->width-1, 2->center.
        sx = cx == 2 ? width / 2 : (cx == 0 ? 0 : width - 1);
        sy = cy == 2 ? height / 2 : (cy == 0 ? 0 : height - 1);
      } else {
        // Uniform grid: cell centres.
        sx = Math.min((cx * width + width / 2) / grid_w, width - 1);
        sy = Math.min((cy * height + height / 2) / grid_h, height - 1);
      }
      final int idx = sy * width + sx;
      if (visited[idx]) {
        continue;
      }
      visited[idx] = true;
      final int rgb;
      final boolean struck;
      if (aa <= 1) {
        camera.makeRay(x0 + sx, y0 + sy, ray);
        hit.reset();
        struck = intersectScene(ray, hit, bvh, rings, stack, stats);
        rgb = struck
            ? shade(ray, hit, bvh, stack, shadow_ray, shadow_hit, jitter, stats)
            : pixels[idx];
      } else {
        long r = 0, g = 0, b = 0;
        boolean hit_any = false;
        jitter.setSeed((x0 + sx) * 73856093L ^ (y0 + sy) * 19349663L
            ^ 0x9E3779B9L);
        for (int sy2 = 0; sy2 < aa; sy2++) {
          for (int sx2 = 0; sx2 < aa; sx2++) {
            final double sub_x =
                x0 + sx + (sx2 + jitter.nextDouble()) / aa;
            final double sub_y =
                y0 + sy + (sy2 + jitter.nextDouble()) / aa;
            camera.makeRay(sub_x, sub_y, ray);
            hit.reset();
            if (intersectScene(ray, hit, bvh, rings, stack, stats)) {
              final int sm =
                  shade(ray, hit, bvh, stack, shadow_ray, shadow_hit, jitter, stats);
              r += (sm >> 16) & 0xFF;
              g += (sm >> 8) & 0xFF;
              b += sm & 0xFF;
              hit_any = true;
            } else {
              final int sm = backgroundAt(scenic, background_rgb, ray,
                  (int) Math.round(sub_x), (int) Math.round(sub_y));
              r += (sm >> 16) & 0xFF;
              g += (sm >> 8) & 0xFF;
              b += sm & 0xFF;
            }
          }
        }
        struck = hit_any;
        final int samples = aa * aa;
        rgb = struck
            ? 0xFF000000 | (int) (r / samples) << 16
                | (int) (g / samples) << 8 | (int) (b / samples)
            : pixels[idx];
      }
      if (struck) {
        pixels[idx] = rgb;
        if (stats != null) {
          stats.add(sx, sy);
        }
        if (sx > 0) {
          flood[stack_top++] = idx - 1;
        }
        if (sx + 1 < width) {
          flood[stack_top++] = idx + 1;
        }
        if (sy > 0) {
          flood[stack_top++] = idx - width;
        }
        if (sy + 1 < height) {
          flood[stack_top++] = idx + width;
        }
      }
    }
    return stack_top;
  }

  private static void renderTileFloodFill(final int x0, final int y0, final int width,
      int height, final RayCamera camera, final BVH bvh, final RTRing[] rings, final int[] pixels,
      HitStats stats, final BufferedImage scenic, final int background_rgb, final Ray ray,
      Hit hit, final int[] stack, final Ray shadow_ray, final Hit shadow_hit,
      JitterRandom jitter, final int aa) {
    if (RendererDelegator.simple_lighting
        && RendererDelegator.coarse_to_fine > 0) {
      // Coarse-to-fine: only trace edges, fill interiors. (Tim, 2026-10-03)
      renderTileCoarseToFine(x0, y0, width, height, camera, bvh, rings,
          pixels, stats, scenic, background_rgb, ray, hit, stack,
          shadow_ray, shadow_hit, jitter, aa, 1, null);
      return;
    }
    // Blank the tile with the background. If there's no scenic texture,
    // a single fill is enough (no per-pixel rays). (Tim, 2026-10-03)
    // In debug mode ("Show rendering details", Tim, 2026-10-04) skip
    // the background fill: the pixel array starts zeroed, so untraced
    // pixels stay black (Tim, 2026-12-13: black background in this
    // mode; the red tile/content boxes are drawn elsewhere).
    final boolean debug =
        com.springie.render.modules.modern.RendererTileManager
            .show_active_tiles;
    if (!debug) {
      if (scenic == null) {
        java.util.Arrays.fill(pixels, 0xFF000000 | background_rgb);
      } else {
        int i = 0;
        for (int y = 0; y < height; y++) {
          for (int x = 0; x < width; x++) {
            camera.makeRay(x0 + x, y0 + y, ray);
            pixels[i++] = backgroundAt(scenic, background_rgb, ray,
                x0 + x, y0 + y);
          }
        }
      }
    }
    final boolean[] visited = new boolean[width * height];
    final int[] flood = new int[width * height];
    int top = 0;
    // Multi-phase seeds (Tim, 2026-10-03): if the uniform seeds miss,
    // try harder before giving up. Phase 1: 8 uniform (4x2 grid).
    // Phase 2: 4 corners + center. Phase 3: 4x4 dense grid. Deterministic,
    // so renders are reproducible. If all fail, the tile is empty.
    // Phase 1: 8 uniform seeds (4x2 grid, cell centres).
    top = seedPhase(x0, y0, width, height, camera, bvh, rings, pixels,
        stats, scenic, background_rgb, ray, hit, stack, shadow_ray,
        shadow_hit, jitter, aa, visited, flood, top,
        new int[]{0, 1, 2, 3, 0, 1, 2, 3},
        new int[]{0, 0, 0, 0, 1, 1, 1, 1}, 4, 2);
    if (top == 0) {
      // Phase 2: 4 corners + center.
      top = seedPhase(x0, y0, width, height, camera, bvh, rings, pixels,
          stats, scenic, background_rgb, ray, hit, stack, shadow_ray,
          shadow_hit, jitter, aa, visited, flood, top,
          new int[]{0, 0, 1, 1, 2},
          new int[]{0, 1, 0, 1, 2}, 2, 2);
    }
    if (top == 0) {
      // Phase 3: 4x4 dense grid.
      top = seedPhase(x0, y0, width, height, camera, bvh, rings, pixels,
          stats, scenic, background_rgb, ray, hit, stack, shadow_ray,
          shadow_hit, jitter, aa, visited, flood, top,
          new int[]{0, 1, 2, 3, 0, 1, 2, 3, 0, 1, 2, 3, 0, 1, 2, 3},
          new int[]{0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3},
          4, 4);
    }
    if (top == 0) {
      // No seed hit: tile is empty, background stands.
      return;
    }
    final int samples = aa * aa;
    while (top > 0) {
      final int idx = flood[--top];
      if (visited[idx]) {
        continue;
      }
      visited[idx] = true;
      final int x = idx % width;
      final int y = idx / width;
      final int rgb;
      final boolean struck;
      if (aa <= 1) {
        camera.makeRay(x0 + x, y0 + y, ray);
        hit.reset();
        struck = intersectScene(ray, hit, bvh, rings, stack, stats);
        rgb = struck
            ? shade(ray, hit, bvh, stack, shadow_ray, shadow_hit, jitter, stats)
            : pixels[idx]; // background, already filled
      } else {
        long r = 0;
        long g = 0;
        long b = 0;
        boolean hit_any = false;
        jitter.setSeed(
            (x0 + x) * 73856093L ^ (y0 + y) * 19349663L ^ 0x9E3779B9L);
        for (int sy = 0; sy < aa; sy++) {
          for (int sx = 0; sx < aa; sx++) {
            final double sub_x = x0 + x + (sx + jitter.nextDouble()) / aa;
            final double sub_y = y0 + y + (sy + jitter.nextDouble()) / aa;
            camera.makeRay(sub_x, sub_y, ray);
            hit.reset();
            final int sample_rgb;
            if (intersectScene(ray, hit, bvh, rings, stack, stats)) {
              sample_rgb =
                  shade(ray, hit, bvh, stack, shadow_ray, shadow_hit, jitter, stats);
              hit_any = true;
            } else {
              sample_rgb = backgroundAt(scenic, background_rgb, ray,
                  (int) Math.round(sub_x), (int) Math.round(sub_y));
            }
            r += (sample_rgb >> 16) & 0xFF;
            g += (sample_rgb >> 8) & 0xFF;
            b += sample_rgb & 0xFF;
          }
        }
        struck = hit_any;
        rgb = struck
            ? 0xFF000000 | (int) (r / samples) << 16
                | (int) (g / samples) << 8 | (int) (b / samples)
            : pixels[idx]; // background, already filled
      }
      if (struck) {
        pixels[idx] = rgb;
        if (stats != null) {
          stats.add(x, y);
        }
        // 4-neighbours, inside the tile.
        if (x > 0) {
          final int n = idx - 1;
          if (!visited[n]) {
            flood[top++] = n;
          }
        }
        if (x + 1 < width) {
          final int n = idx + 1;
          if (!visited[n]) {
            flood[top++] = n;
          }
        }
        if (y > 0) {
          final int n = idx - width;
          if (!visited[n]) {
            flood[top++] = n;
          }
        }
        if (y + 1 < height) {
          final int n = idx + width;
          if (!visited[n]) {
            flood[top++] = n;
          }
        }
      }
    }
  }

  /**
   * Coarse-to-fine fill (Tim, 2026-10-03/04): only active when Simple
   * lighting is on. Hierarchical from the dropdown-selected max block size
   * (16, 8, or 4): trace corners (+ edge midpoints for larger blocks); if
   * uniform fill, else subdivide down to 4x4 (or 1 cell when px>1), then
   * trace. With pixelation (px>1), operates on the cell grid where each
   * cell is a px-by-px screen block.
   */
  private static void renderTileCoarseToFine(final int x0, final int y0, final int width,
      int height, final RayCamera camera, final BVH bvh, final RTRing[] rings, final int[] pixels,
      HitStats stats, final BufferedImage scenic, final int background_rgb, final Ray ray,
      Hit hit, final int[] stack, final Ray shadow_ray, final Hit shadow_hit,
      JitterRandom jitter, final int aa, final int px,
      final OccupancyGrid grid) {
    // Blank the tile with the background. In debug mode ("Show
    // rendering details", Tim, 2026-10-04) skip the fill: the pixel
    // array starts zeroed, so skipped/missed pixels stay black
    // (Tim, 2026-12-13: black background in this mode).
    final boolean debug =
        com.springie.render.modules.modern.RendererTileManager
            .show_active_tiles;
    if (!debug) {
      if (scenic == null) {
        // Flat background: single fill, no per-pixel rays.
        java.util.Arrays.fill(pixels, 0xFF000000 | background_rgb);
      } else {
        int i = 0;
        for (int y = 0; y < height; y++) {
          for (int x = 0; x < width; x++) {
            camera.makeRay(x0 + x, y0 + y, ray);
            pixels[i++] = backgroundAt(scenic, background_rgb, ray,
                x0 + x, y0 + y);
          }
        }
      }
    }
    // Cell grid dimensions (px=1: cells are pixels).
    final int cw = (width + px - 1) / px;
    final int ch = (height + px - 1) / px;
    // Tim's hierarchical 4-corner algorithm (2026-10-03/04): start at the
    // dropdown-selected max block size (16, 8, or 4 cells). Trace the
    // corners (+ edge midpoints for larger blocks); if uniform, fill.
    // Else subdivide into quadrants down to min block, then trace.
    // Guard only: renderTile routes "Off" (0) to the exact path, but
    // a direct caller with 0 must not hang -- the loop steps by
    // max_cs, so a literal 0 would never advance.
    final int max_cs = Math.max(4, RendererDelegator.coarse_to_fine);
    // Min block: 4 cells when px=1, else 1 cell (Tim, 2026-10-04).
    final int min_cs = px > 1 ? 1 : 4;
    // Per-tile sample cache (Tim, 2026-12-13): shared-edge samples,
    // split corners and min-block traces revisit points; each
    // distinct point costs at most one ray per tile.
    final SampleCache cache = SampleCache.begin(cw, ch);
    for (int by = 0; by < ch; by += max_cs) {
      for (int bx = 0; bx < cw; bx += max_cs) {
        renderBlock(x0, y0, bx, by, Math.min(bx + max_cs, cw),
            Math.min(by + max_cs, ch), max_cs, min_cs, px, camera, bvh,
            rings, ray, hit, stack, shadow_ray, shadow_hit, jitter, pixels,
            width, stats, null, grid, cache);
      }
    }
  }

  /**
   * Renders one quadrant child with optimistic sample reuse (Tim,
   * 2026-10-04). Corners matching parent samples exactly are reused;
   * corners adjacent to parent samples are reused optimistically and
   * verified with fresh traces before filling. Only truly-new corners
   * are traced immediately. If the optimistic test fails, or
   * verification fails, falls back to full renderBlock (reusing the
   * fresh traces via inherited samples).
   */
  private static void renderQuadrant(final int x0, final int y0,
      final int qx0, final int qy0, final int qx1, final int qy1,
      final int cs, final int min_cs, final int px, final RayCamera camera,
      final BVH bvh, final RTRing[] rings, final Ray ray, final Hit hit,
      final int[] stack, final Ray shadow_ray, final Hit shadow_hit,
      final JitterRandom jitter, final int[] pixels, final int width,
      final HitStats stats, final BlockSamples parent,
      final OccupancyGrid grid, final SampleCache cache) {
    if (gridProvesEmpty(grid, x0, y0, qx0, qy0, qx1, qy1, px)) {
      // No element can touch this quadrant: zero rays. The background
      // pre-fill stands (black in debug mode, where no fill ran).
      fillGridSkipped(pixels, width, qx0, qy0, qx1, qy1, px);
      return;
    }
    final BlockSamples child = new BlockSamples();
    final boolean[] optimistic = new boolean[4];
    final int[] cx = {qx0, qx1 - 1, qx0, qx1 - 1};
    final int[] cy = {qy0, qy0, qy1 - 1, qy1 - 1};
    for (int i = 0; i < 4; i++) {
      child.sx[child.n] = cx[i];
      child.sy[child.n] = cy[i];
      final int pi = parent.find(cx[i], cy[i]);
      if (pi >= 0) {
        child.prim[child.n] = parent.prim[pi];
        child.rgb[child.n] = parent.rgb[pi];
      } else {
        final int qi = parent.findAdjacent(cx[i], cy[i]);
        if (qi >= 0) {
          child.prim[child.n] = parent.prim[qi];
          child.rgb[child.n] = parent.rgb[qi];
          optimistic[child.n] = true;
        } else {
          final int index = sampleCell(cache, grid, x0, y0, cx[i],
              cy[i], px, camera, bvh, rings, ray, hit, stack,
              shadow_ray, shadow_hit, jitter, stats);
          child.prim[child.n] = cache.primAt(index);
          child.rgb[child.n] = cache.rgbAt(index);
        }
      }
      child.n++;
    }
    if (samplesUniform(child)) {
      // Verify optimistic samples with fresh traces before filling.
      boolean verified = true;
      for (int i = 0; i < 4; i++) {
        if (optimistic[i]) {
          final int index = sampleCell(cache, grid, x0, y0,
              child.sx[i], child.sy[i], px, camera, bvh, rings, ray,
              hit, stack, shadow_ray, shadow_hit, jitter, stats);
          final Primitive p = cache.primAt(index);
          final int rgb = cache.rgbAt(index);
          // Must match the optimistically reused sample.
          if (p != child.prim[i] || !colorsMatch(rgb, child.rgb[i])) {
            verified = false;
            child.prim[i] = p;
            child.rgb[i] = rgb;
          }
        }
      }
      if (verified && samplesUniform(child)) {
        if (samplesSeenHit(child)) {
          fillBlock(pixels, width, qx0, qy0, qx1, qy1, px, child, stats);
          return;
        }
        // All background: thin-cable check (Tim, 2026-10-04).
        if (!thinFeaturePossible(x0, y0, qx0, qy0, qx1, qy1, px,
            camera, bvh, rings, ray, hit, stack, child, grid, stats,
            cache, shadow_ray, shadow_hit, jitter)) {
          // Truly background: in debug mode, mark sampled positions
          // with their traced result (Tim, 2026-10-04).
          if (com.springie.render.modules.modern.RendererTileManager
              .show_active_tiles) {
            fillSkippedBackground(pixels, width, qx0, qy0, qx1, qy1, px,
                child);
          }
          return;
        }
        // Else fall through to full render.
      }
    }
    // Not uniform, or verification failed, or thin cable found: full
    // render, reusing traces.
    renderBlock(x0, y0, qx0, qy0, qx1, qy1, cs, min_cs, px, camera, bvh,
        rings, ray, hit, stack, shadow_ray, shadow_hit, jitter, pixels,
        width, stats, child, grid, cache);
  }

  /**
   * Renders one block (in cell coordinates): try blockUniform; if not
   * uniform and bigger than min_cs, split into quadrants and recurse;
   * else trace every cell.
   */
  private static void renderBlock(final int x0, final int y0, final int bx,
      final int by, final int x_end, final int y_end, final int cs,
      final int min_cs, final int px, final RayCamera camera,
      final BVH bvh, final RTRing[] rings, final Ray ray, final Hit hit,
      final int[] stack, final Ray shadow_ray, final Hit shadow_hit,
      final JitterRandom jitter, final int[] pixels, final int width,
      final HitStats stats, final BlockSamples inherited,
      final OccupancyGrid grid, final SampleCache cache) {
    if (gridProvesEmpty(grid, x0, y0, bx, by, x_end, y_end, px)) {
      // No element can touch this block: zero rays. The background
      // pre-fill stands (black in debug mode, where no fill ran) --
      // which is also what erases geometry that was here last frame,
      // so the grid needs
      // only the current frame's boxes.
      fillGridSkipped(pixels, width, bx, by, x_end, y_end, px);
      return;
    }
    final BlockSamples samples = new BlockSamples();
    if (cs > min_cs && blockUniform(x0, y0, bx, by, x_end, y_end, px,
        camera, bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
        jitter, pixels, width, stats, samples, inherited, grid, cache)) {
      return;
    }
    if ((cs == 32 || cs == 16 || cs == 8) && x_end - bx == cs
        && y_end - by == cs) {
      // Tim, 2026-10-04: intermediate cs x (cs/2) split before quadrants.
      // Reuses the parent samples; only the cut edge's new corners traced.
      if (tryIntermediateSplit(x0, y0, bx, by, cs, px, camera, bvh, rings,
          ray, hit, stack, shadow_ray, shadow_hit, jitter, pixels, width,
          stats, samples, min_cs, grid, cache)) {
        return;
      }
    }
    if (cs > min_cs) {
      // Not uniform: split into quadrants with optimistic reuse (Tim,
      // 2026-10-04). Child corners reusing parent samples exactly or
      // adjacently (verified before filling) avoid re-tracing points
      // right next to already-traced ones.
      final int half = cs / 2;
      final int mx = bx + half;
      final int my = by + half;
      renderQuadrant(x0, y0, bx, by, Math.min(mx, x_end),
          Math.min(my, y_end), half, min_cs, px, camera, bvh, rings, ray,
          hit, stack, shadow_ray, shadow_hit, jitter, pixels, width,
          stats, samples, grid, cache);
      if (mx < x_end) {
        renderQuadrant(x0, y0, mx, by, x_end, Math.min(my, y_end), half,
            min_cs, px, camera, bvh, rings, ray, hit, stack, shadow_ray,
            shadow_hit, jitter, pixels, width, stats, samples, grid, cache);
      }
      if (my < y_end) {
        renderQuadrant(x0, y0, bx, my, Math.min(mx, x_end), y_end, half,
            min_cs, px, camera, bvh, rings, ray, hit, stack, shadow_ray,
            shadow_hit, jitter, pixels, width, stats, samples, grid, cache);
      }
      if (mx < x_end && my < y_end) {
        renderQuadrant(x0, y0, mx, my, x_end, y_end, half, min_cs, px,
            camera, bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
            jitter, pixels, width, stats, samples, grid, cache);
      }
      return;
    }
    // Min block (or smaller edge block): try fill, else trace all cells.
    final BlockSamples min_samples = new BlockSamples();
    if (blockUniform(x0, y0, bx, by, x_end, y_end, px, camera, bvh, rings,
        ray, hit, stack, shadow_ray, shadow_hit, jitter, pixels, width,
        stats, min_samples, inherited, grid, cache)) {
      return;
    }
    for (int cy = by; cy < y_end; cy++) {
      for (int cx = bx; cx < x_end; cx++) {
        // Sample through the cache/grid veto (the uniformity test's
        // corners are already cached, so they are not retraced),
        // then replicate px-by-px, clamped to the tile.
        final int index = sampleCell(cache, grid, x0, y0, cx, cy, px,
            camera, bvh, rings, ray, hit, stack, shadow_ray,
            shadow_hit, jitter, stats);
        if (cache.primAt(index) != null) {
          final int rgb = cache.rgbAt(index);
          final int x0_px = cx * px;
          final int y0_px = cy * px;
          final int x1_px = Math.min(x0_px + px, width);
          final int y1_px = Math.min(y0_px + px,
              pixels.length / width);
          for (int y = y0_px; y < y1_px; y++) {
            for (int x = x0_px; x < x1_px; x++) {
              pixels[y * width + x] = rgb;
            }
          }
        }
        // Else: background, already filled.
      }
    }
  }

  /**
   * Samples one tile-local cell (cx, cy) through the per-tile cache
   * and the occupancy-grid veto (Tim, 2026-12-13), returning the
   * cache index of the result. A cached point costs no ray. A point
   * whose screen pixel (the px-by-px block's top-left, where the
   * ray goes) sits in an unmarked grid cell is a proved miss --
   * marking is conservative for every primitive, selection rings
   * included -- so the miss is synthesized and cached, no ray
   * fired. Otherwise the ray is traced, shaded, and cached.
   * Inherited/optimistic samples are deliberately not stored here:
   * an optimistic sample holds a neighbouring point's result, and
   * caching it under this cell would poison the cache.
   */
  private static int sampleCell(final SampleCache cache,
      final OccupancyGrid grid, final int x0, final int y0,
      final int cx, final int cy, final int px,
      final RayCamera camera, final BVH bvh, final RTRing[] rings,
      final Ray ray, final Hit hit, final int[] stack,
      final Ray shadow_ray, final Hit shadow_hit,
      final JitterRandom jitter, final HitStats stats) {
    final int cached = cache.find(cx, cy);
    if (cached >= 0) {
      return cached;
    }
    final int sx = x0 + cx * px;
    final int sy = y0 + cy * px;
    if (grid != null && !grid.isMarked(sx, sy)) {
      return cache.store(cx, cy, null, 0);
    }
    final Primitive prim = samplePrimitive(sx, sy, camera, bvh,
        rings, ray, hit, stack, stats);
    final int rgb = prim == null ? 0 : shade(ray, hit, bvh, stack,
        shadow_ray, shadow_hit, jitter, stats);
    return cache.store(cx, cy, prim, rgb);
  }

  /**
   * Traces a single ray, returning the primitive hit (or null for
   * background). Leaves the hit in the reusable Hit object.
   */
  private static Primitive samplePrimitive(final int x, final int y,
      final RayCamera camera, final BVH bvh, final RTRing[] rings,
      final Ray ray, final Hit hit, final int[] stack,
      final HitStats stats) {
    camera.makeRay(x, y, ray);
    hit.reset();
    if (!intersectScene(ray, hit, bvh, rings, stack, stats)) {
      return null;
    }
    return hit.primitive;
  }

  /**
   * Traces a single interior sample; returns true if it matches the
   * corner verdict (same primitive, or background if all corners missed).
   */
  /**
   * Returns true if two shaded colors are close enough to fill a block
   * with one of them. Fog and shadows can vary the shade across a large
   * primitive; if the variation is visible, subdivide instead of filling.
   * (Tim, 2026-10-04)
   */
  private static boolean colorsMatch(final int rgb1, final int rgb2) {
    final int r1 = (rgb1 >> 16) & 0xFF;
    final int g1 = (rgb1 >> 8) & 0xFF;
    final int b1 = rgb1 & 0xFF;
    final int r2 = (rgb2 >> 16) & 0xFF;
    final int g2 = (rgb2 >> 8) & 0xFF;
    final int b2 = rgb2 & 0xFF;
    // Threshold: 3/255 per channel (just-noticeable).
    return Math.abs(r1 - r2) <= 3 && Math.abs(g1 - g2) <= 3
        && Math.abs(b1 - b2) <= 3;
  }

  /**
   * Holds traced samples for a block, so a parent block's samples can be
   * reused when testing subdivisions (Tim, 2026-10-04: intermediate
   * 16x8/8x16 split). Positions are in cell coordinates, tile-relative.
   */
  private static final class BlockSamples {
    int n;
    final int[] sx = new int[8];
    final int[] sy = new int[8];
    final Primitive[] prim = new Primitive[8];
    final int[] rgb = new int[8];

    /** Finds a sample at (x, y), or -1. */
    int find(final int x, final int y) {
      for (int i = 0; i < n; i++) {
        if (sx[i] == x && sy[i] == y) {
          return i;
        }
      }
      return -1;
    }

    /**
     * Finds a sample within 1 cell (Chebyshev distance) of (x, y), or -1.
     * Used for optimistic reuse (Tim, 2026-10-04): child corners landing
     * next to parent samples reuse them, verified later before filling.
     */
    int findAdjacent(final int x, final int y) {
      for (int i = 0; i < n; i++) {
        if (Math.abs(sx[i] - x) <= 1 && Math.abs(sy[i] - y) <= 1) {
          return i;
        }
      }
      return -1;
    }
  }

  /**
   * Samples a block (corners + interior for larger blocks). If all samples
   * hit the same primitive (or all miss) AND produce the same shaded color
   * (fog/shadows can vary it), fills the block and returns true. Otherwise
   * returns false (caller subdivides or traces fully).
   */
  private static boolean blockUniform(final int x0, final int y0,
      final int bx, final int by, final int x_end, final int y_end,
      final int px, final RayCamera camera, final BVH bvh,
      final RTRing[] rings, final Ray ray, final Hit hit, final int[] stack,
      final Ray shadow_ray, final Hit shadow_hit, final JitterRandom jitter,
      final int[] pixels, final int width, final HitStats stats,
      final BlockSamples samples, final BlockSamples inherited,
      final OccupancyGrid grid, final SampleCache cache) {
    // Collect all sample points (in cell coordinates): 4 corners, plus 4
    // edge midpoints for 16x16. (Tim, 2026-10-04: extra samples go on the
    // edge, not center.)
    final int bw = x_end - bx;
    final int bh = y_end - by;
    final int mcx = bx + bw / 2;
    final int mcy = by + bh / 2;
    // Max 8 samples: 4 corners + 4 edge midpoints (16x16 only).
    samples.n = 0;
    samples.sx[samples.n] = bx; samples.sy[samples.n] = by; samples.n++;
    samples.sx[samples.n] = x_end - 1; samples.sy[samples.n] = by; samples.n++;
    samples.sx[samples.n] = bx; samples.sy[samples.n] = y_end - 1; samples.n++;
    samples.sx[samples.n] = x_end - 1; samples.sy[samples.n] = y_end - 1; samples.n++;
    if (bw >= 16) {
      samples.sx[samples.n] = mcx; samples.sy[samples.n] = by; samples.n++;
      samples.sx[samples.n] = mcx; samples.sy[samples.n] = y_end - 1; samples.n++;
      samples.sx[samples.n] = bx; samples.sy[samples.n] = mcy; samples.n++;
      samples.sx[samples.n] = x_end - 1; samples.sy[samples.n] = mcy; samples.n++;
    }
    // Trace and shade all samples, reusing inherited ones exactly.
    for (int i = 0; i < samples.n; i++) {
      final int pi = inherited == null ? -1
          : inherited.find(samples.sx[i], samples.sy[i]);
      if (pi >= 0) {
        samples.prim[i] = inherited.prim[pi];
        samples.rgb[i] = inherited.rgb[pi];
      } else {
        final int index = sampleCell(cache, grid, x0, y0,
            samples.sx[i], samples.sy[i], px, camera, bvh, rings,
            ray, hit, stack, shadow_ray, shadow_hit, jitter, stats);
        samples.prim[i] = cache.primAt(index);
        samples.rgb[i] = cache.rgbAt(index);
      }
    }
    if (!samplesUniform(samples)) {
      return false;  // Subdivide.
    }
    if (!samplesSeenHit(samples)) {
      // All missed: background. Extra thin-cable check (Tim, 2026-10-04)
      // before allowing the fill.
      if (thinFeaturePossible(x0, y0, bx, by, x_end, y_end, px,
          camera, bvh, rings, ray, hit, stack, samples, grid, stats,
          cache, shadow_ray, shadow_hit, jitter)) {
        return false;  // Hit a thin feature: subdivide.
      }
      // Truly background: in debug mode, mark the sampled positions
      // with their traced result; the unsampled interior is black too
      // (Tim, 2026-12-13: black background in this mode).
      if (com.springie.render.modules.modern.RendererTileManager
          .show_active_tiles) {
        fillSkippedBackground(pixels, width, bx, by, x_end, y_end, px,
            samples);
      }
      return true;
    }
    // Uniform: fill the block.
    fillBlock(pixels, width, bx, by, x_end, y_end, px, samples, stats);
    return true;
  }

  /**
   * Uniformity test: all samples hit the same primitive (or all miss) AND
   * produce the same shaded color (fog/shadows can vary it). (Tim, 2026-10-04)
   */
  /**
   * Intermediate split (Tim, 2026-10-04): a non-uniform cs×cs block tries
   * cs×(cs/2) or (cs/2)×cs halves before quadrants. Reuses the parent's
   * samples; only the cut edge's new corners are traced (2 for 16x16,
   * which has edge midpoints; 4 for 8x8). The split direction is picked
   * heuristically: whichever axis has lower within-half color variation
   * among the existing samples is "more promising".
   * Returns true if both halves were resolved (filled or subdivided).
   */
  private static boolean tryIntermediateSplit(final int x0, final int y0,
      final int bx, final int by, final int cs, final int px,
      final RayCamera camera, final BVH bvh, final RTRing[] rings,
      final Ray ray, final Hit hit, final int[] stack, final Ray shadow_ray,
      final Hit shadow_hit, final JitterRandom jitter, final int[] pixels,
      final int width, final HitStats stats, final BlockSamples parent,
      final int min_cs, final OccupancyGrid grid,
      final SampleCache cache) {
    // Parent sample indices: 0=TL, 1=TR, 2=BL, 3=BR, 4=TM, 5=BM, 6=ML,
    // 7=MR (midpoints only for 16x16).
    final int half = cs / 2;
    final int h_score;
    final int v_score;
    if (cs >= 16) {
      h_score = variation(parent, new int[]{0, 1, 4})
          + variation(parent, new int[]{2, 3, 5, 6, 7});
      v_score = variation(parent, new int[]{0, 2, 6})
          + variation(parent, new int[]{1, 3, 4, 5, 7});
    } else {
      h_score = variation(parent, new int[]{0, 1})
          + variation(parent, new int[]{2, 3});
      v_score = variation(parent, new int[]{0, 2})
          + variation(parent, new int[]{1, 3});
    }
    final boolean horizontal = h_score <= v_score;
    // Halves as {x0, y0, x1, y1} in cell coords.
    final int[][] halves;
    if (horizontal) {
      halves = new int[][]{
          {bx, by, bx + cs, by + half},
          {bx, by + half, bx + cs, by + cs}};
    } else {
      halves = new int[][]{
          {bx, by, bx + half, by + cs},
          {bx + half, by, bx + cs, by + cs}};
    }
    for (int h = 0; h < 2; h++) {
      final int hx0 = halves[h][0];
      final int hy0 = halves[h][1];
      final int hx1 = halves[h][2];
      final int hy1 = halves[h][3];
      if (gridProvesEmpty(grid, x0, y0, hx0, hy0, hx1, hy1, px)) {
        // No element can touch this half: zero rays.
        fillGridSkipped(pixels, width, hx0, hy0, hx1, hy1, px);
        continue;
      }
      final BlockSamples half_samples = new BlockSamples();
      // 4 corners: (hx0,hy0), (hx1-1,hy0), (hx0,hy1-1), (hx1-1,hy1-1).
      // Reuse parent samples where available; trace the rest.
      final int[] cx = {hx0, hx1 - 1, hx0, hx1 - 1};
      final int[] cy = {hy0, hy0, hy1 - 1, hy1 - 1};
      for (int i = 0; i < 4; i++) {
        final int pi = parent.find(cx[i], cy[i]);
        half_samples.sx[half_samples.n] = cx[i];
        half_samples.sy[half_samples.n] = cy[i];
        if (pi >= 0) {
          half_samples.prim[half_samples.n] = parent.prim[pi];
          half_samples.rgb[half_samples.n] = parent.rgb[pi];
        } else {
          final int index = sampleCell(cache, grid, x0, y0, cx[i],
              cy[i], px, camera, bvh, rings, ray, hit, stack,
              shadow_ray, shadow_hit, jitter, stats);
          half_samples.prim[half_samples.n] = cache.primAt(index);
          half_samples.rgb[half_samples.n] = cache.rgbAt(index);
        }
        half_samples.n++;
      }
      if (samplesUniform(half_samples)) {
        if (samplesSeenHit(half_samples)) {
          fillBlock(pixels, width, hx0, hy0, hx1, hy1, px, half_samples,
              stats);
        } else if (thinFeaturePossible(x0, y0, hx0, hy0, hx1, hy1,
            px, camera, bvh, rings, ray, hit, stack, half_samples,
            grid, stats, cache, shadow_ray, shadow_hit, jitter)) {
          // Thin cable in a background half: subdivide (Tim, 2026-10-04).
          final int child = cs / 2;
          if (horizontal) {
            final int mx = hx0 + half;
            renderBlock(x0, y0, hx0, hy0, mx, hy1, child, min_cs, px,
                camera, bvh, rings, ray, hit, stack, shadow_ray,
                shadow_hit, jitter, pixels, width, stats, half_samples, grid, cache);
            renderBlock(x0, y0, mx, hy0, hx1, hy1, child, min_cs, px,
                camera, bvh, rings, ray, hit, stack, shadow_ray,
                shadow_hit, jitter, pixels, width, stats, half_samples, grid, cache);
          } else {
            final int my = hy0 + half;
            renderBlock(x0, y0, hx0, hy0, hx1, my, child, min_cs, px,
                camera, bvh, rings, ray, hit, stack, shadow_ray,
                shadow_hit, jitter, pixels, width, stats, half_samples, grid, cache);
            renderBlock(x0, y0, hx0, my, hx1, hy1, child, min_cs, px,
                camera, bvh, rings, ray, hit, stack, shadow_ray,
                shadow_hit, jitter, pixels, width, stats, half_samples, grid, cache);
          }
        }
        // Else: truly background, already pre-filled.
      } else {
        // Not uniform: split the half into two (cs/2)x(cs/2) blocks,
        // reusing the half's samples.
        final int child = cs / 2;
        if (horizontal) {
          final int mx = hx0 + half;
          renderBlock(x0, y0, hx0, hy0, mx, hy1, child, min_cs, px, camera,
              bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
              jitter, pixels, width, stats, half_samples, grid, cache);
          renderBlock(x0, y0, mx, hy0, hx1, hy1, child, min_cs, px, camera,
              bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
              jitter, pixels, width, stats, half_samples, grid, cache);
        } else {
          final int my = hy0 + half;
          renderBlock(x0, y0, hx0, hy0, hx1, my, child, min_cs, px, camera,
              bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
              jitter, pixels, width, stats, half_samples, grid, cache);
          renderBlock(x0, y0, hx0, my, hx1, hy1, child, min_cs, px, camera,
              bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
              jitter, pixels, width, stats, half_samples, grid, cache);
        }
      }
    }
    return true;
  }

  /**
   * Heuristic variation of a sample subset: count of samples not matching
   * the first (different primitive or non-matching color). Lower means the
   * subset is more internally uniform. (Tim, 2026-10-04)
   */
  private static int variation(final BlockSamples s, final int[] indices) {
    int v = 0;
    final Primitive p0 = s.prim[indices[0]];
    final int rgb0 = s.rgb[indices[0]];
    for (int k = 1; k < indices.length; k++) {
      final int i = indices[k];
      if (s.prim[i] != p0 || !colorsMatch(s.rgb[i], rgb0)) {
        v++;
      }
    }
    return v;
  }

  /**
   * True when the occupancy grid proves no element can paint in the
   * block (cell coordinates, tile-relative): its screen rectangle
   * touches no marked cell. Always false without a grid.
   */
  private static boolean gridProvesEmpty(final OccupancyGrid grid,
      final int x0, final int y0, final int bx, final int by,
      final int x_end, final int y_end, final int px) {
    return grid != null && !grid.anyMarked(x0 + bx * px, y0 + by * px,
        x0 + x_end * px - 1, y0 + y_end * px - 1);
  }

  /**
   * Paints a grid-skipped block in debug mode: solid black, zero
   * rays -- the black background Tim asked for in "Show rendering
   * details" (2026-12-13), with the red tile/content boxes drawn
   * elsewhere. Outside debug mode the background pre-fill (flat or
   * scenic) already stands and this does nothing.
   */
  private static void fillGridSkipped(final int[] pixels, final int width,
      final int bx, final int by, final int x_end, final int y_end,
      final int px) {
    if (com.springie.render.modules.modern.RendererTileManager
        .show_active_tiles) {
      fillSkippedBackground(pixels, width, bx, by, x_end, y_end, px,
          new BlockSamples());
    }
  }

  /**
   * The all-miss verdict: could a thin feature still hide in this
   * block, so the caller must subdivide? With an occupancy grid the
   * grid answers -- marked means geometry may be here (including a
   * cable wholly inside the block, which the perimeter probe missed),
   * unmarked means proved blank. Without a grid, the old perimeter
   * probe runs exactly as before.
   */
  private static boolean thinFeaturePossible(final int x0, final int y0,
      final int bx, final int by, final int x_end, final int y_end,
      final int px, final RayCamera camera, final BVH bvh,
      final RTRing[] rings, final Ray ray, final Hit hit,
      final int[] stack, final BlockSamples samples,
      final OccupancyGrid grid, final HitStats stats,
      final SampleCache cache, final Ray shadow_ray,
      final Hit shadow_hit, final JitterRandom jitter) {
    if (grid != null) {
      return grid.anyMarked(x0 + bx * px, y0 + by * px,
          x0 + x_end * px - 1, y0 + y_end * px - 1);
    }
    return extraBackgroundSamplesHit(x0, y0, bx, by, x_end, y_end, px,
        camera, bvh, rings, ray, hit, stack, samples, stats, cache,
        shadow_ray, shadow_hit, jitter);
  }

  /**
   * Progressive background safety check (Tim, 2026-10-04): when all
   * primary samples miss, thin cables can slip between them. Refines
   * progressively: 1/2 points, then 1/4, then 1/8, down to every pixel.
   * Stops at the first hit (caller subdivides). Only runs for background
   * blocks. Scales 4x4 to 32x32.
   */
  private static boolean extraBackgroundSamplesHit(final int x0,
      final int y0, final int bx, final int by, final int x_end,
      final int y_end, final int px, final RayCamera camera, final BVH bvh,
      final RTRing[] rings, final Ray ray, final Hit hit, final int[] stack,
      final BlockSamples samples, final HitStats stats,
      final SampleCache cache, final Ray shadow_ray,
      final Hit shadow_hit, final JitterRandom jitter) {
    final int cs = x_end - bx;
    if (cs < 4) {
      return false;
    }
    // Start below the primary sampling density: 1/2 already done for
    // cs>=16 (edge midpoints), so start at 1/4; else start at 1/2.
    // Continue down to every pixel (spacing 1) to catch 1-pixel cables.
    int step = (cs >= 16) ? cs / 4 : cs / 2;
    while (step >= 1) {
      // New positions at this level: odd multiples of step.
      for (int i = 1; i * step < cs; i += 2) {
        final int q = bx + i * step;
        // Top edge (y=by) and bottom edge (y=y_end-1).
        if (samples.find(q, by) < 0 && cache.primAt(sampleCell(cache,
            null, x0, y0, q, by, px, camera, bvh, rings, ray, hit,
            stack, shadow_ray, shadow_hit, jitter, stats)) != null) {
          return true;
        }
        if (samples.find(q, y_end - 1) < 0 && cache.primAt(
            sampleCell(cache, null, x0, y0, q, y_end - 1, px, camera,
                bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
                jitter, stats)) != null) {
          return true;
        }
      }
      // Left edge (x=bx) and right edge (x=x_end-1). The q bound is
      // the block height, not cs: an edge block can be shorter than
      // cs, and probing below it (as this once did) samples outside
      // the block -- and outside the tile's sample cache.
      for (int i = 1; i * step < y_end - by; i += 2) {
        final int q = by + i * step;
        if (samples.find(bx, q) < 0 && cache.primAt(sampleCell(cache,
            null, x0, y0, bx, q, px, camera, bvh, rings, ray, hit,
            stack, shadow_ray, shadow_hit, jitter, stats)) != null) {
          return true;
        }
        if (samples.find(x_end - 1, q) < 0 && cache.primAt(
            sampleCell(cache, null, x0, y0, x_end - 1, q, px, camera,
                bvh, rings, ray, hit, stack, shadow_ray, shadow_hit,
                jitter, stats)) != null) {
          return true;
        }
      }
      step /= 2;
    }
    return false;
  }

  private static boolean samplesUniform(final BlockSamples s) {
    Primitive first_prim = null;
    int first_rgb = 0;
    boolean seen_hit = false;
    boolean seen_miss = false;
    boolean first = true;
    for (int i = 0; i < s.n; i++) {
      final Primitive p = s.prim[i];
      if (p == null) {
        seen_miss = true;
        if (seen_hit) {
          return false;  // Mixed hit/miss.
        }
        continue;
      }
      seen_hit = true;
      if (seen_miss) {
        return false;  // Mixed miss/hit.
      }
      if (first) {
        first_prim = p;
        first_rgb = s.rgb[i];
        first = false;
      } else if (p != first_prim || !colorsMatch(s.rgb[i], first_rgb)) {
        return false;  // Different primitive or shade.
      }
    }
    return true;
  }

  /** True if any sample hit a primitive. */
  private static boolean samplesSeenHit(final BlockSamples s) {
    for (int i = 0; i < s.n; i++) {
      if (s.prim[i] != null) {
        return true;
      }
    }
    return false;
  }

  /**
   * Fills a block's cells, replicating px-by-px (tile-relative). In debug
   * mode ("Show rendering details") sampled positions keep their real
   * color and the rest go red (skipped interior of a uniform-hit
   * block); background blocks are black (see fillSkippedBackground).
   * Otherwise all go the uniform shade. (Tim, 2026-10-03/04)
   */
  private static void fillBlock(final int[] pixels, final int width,
      final int bx, final int by, final int x_end, final int y_end,
      final int px, final BlockSamples samples, final HitStats stats) {
    final boolean debug = RendererTileManager.show_active_tiles;
    // All samples share the shade when uniform; take the first hit's.
    int fill_rgb = 0;
    for (int i = 0; i < samples.n; i++) {
      if (samples.prim[i] != null) {
        fill_rgb = samples.rgb[i];
        break;
      }
    }
    final int red_rgb = 0xFFFF0000;
    final int height = pixels.length / width;
    for (int cy = by; cy < y_end; cy++) {
      for (int cx = bx; cx < x_end; cx++) {
        final boolean sampled = samples.find(cx, cy) >= 0;
        final int rgb;
        if (debug) {
          rgb = sampled ? fill_rgb : red_rgb;
        } else {
          rgb = fill_rgb;
        }
        // Replicate across the px-by-px block, clamped to tile bounds
        // (Tim, 2026-10-04: fixes overflow on partial edge cells).
        final int x0_px = cx * px;
        final int y0_px = cy * px;
        final int x1_px = Math.min(x0_px + px, width);
        final int y1_px = Math.min(y0_px + px, height);
        for (int y = y0_px; y < y1_px; y++) {
          for (int x = x0_px; x < x1_px; x++) {
            pixels[y * width + x] = rgb;
          }
        }
      }
    }
    // Record the filled pixels as hits, so "Show active tiles" still
    // draws the tile's red outline when coarse-to-fine is on. (Tim, 2026-10-03)
    // Stats may be null: the no-tracking renderTile overload passes
    // null, and every other stats use in this file guards for it
    // (Tim, 2026-11-08).
    if (stats != null) {
      stats.add(bx * px, by * px);
      stats.add((x_end - 1) * px, (y_end - 1) * px);
    }
  }

  /**
   * Fills a skipped background block in debug mode (Tim, 2026-10-04):
   * the sampled positions (corners, edge samples) show their actual
   * traced result, and the unsampled interior is black -- the black
   * background Tim asked for in "Show rendering details"
   * (2026-12-13), replacing the old dark-red debug fill. The red
   * tile/content boxes are drawn elsewhere and stay.
   */
  private static void fillSkippedBackground(final int[] pixels,
      final int width, final int bx, final int by, final int x_end,
      final int y_end, final int px, final BlockSamples samples) {
    // Black background for zero-ray pixels (Tim, 2026-12-13: was
    // dark red, and purple before that).
    final int black_rgb = 0xFF000000;
    final int height = pixels.length / width;
    for (int cy = by; cy < y_end; cy++) {
      for (int cx = bx; cx < x_end; cx++) {
        final int si = samples.find(cx, cy);
        final int rgb;
        if (si >= 0) {
          // Traced: show the actual result (black for background).
          rgb = samples.prim[si] == null ? 0xFF000000 : samples.rgb[si];
        } else {
          // Not traced: black background.
          rgb = black_rgb;
        }
        final int x0_px = cx * px;
        final int y0_px = cy * px;
        final int x1_px = Math.min(x0_px + px, width);
        final int y1_px = Math.min(y0_px + px, height);
        for (int y = y0_px; y < y1_px; y++) {
          for (int x = x0_px; x < x1_px; x++) {
            pixels[y * width + x] = rgb;
          }
        }
      }
    }
  }

  /**
   * Sparse tile rendering (Tim, 2026-12-10): the main ray tracer, but
   * only a random fraction of the pixels are traced; the rest keep
   * the background, so the model shows as a speckle of lit dots --
   * faster, because most rays are never cast, and fainter, because
   * most of the model never gets painted. Each pixel is traced with
   * probability 1 / (step + 1), where the step is the pixellation
   * (granularity) setting: at 1x1 that is 1 pixel in 2, at 2x2 it is
   * 1 in 3, at 3x3 it is 1 in 4, and so on. The choice is re-rolled every
   * tile render, so the speckle shimmers from frame to frame instead
   * of sitting on a fixed grid. Unlike pixellation, a traced shade is
   * never replicated to its neighbours. With anti-aliasing on, the
   * aa-by-aa sub-pixel rays spread across the one sampled pixel,
   * exactly as in the per-pixel path.
   */
  private static void renderTileSparse(final int x0, final int y0, final int width,
      final int height, final RayCamera camera, final BVH bvh, final RTRing[] rings,
      final int[] pixels, final HitStats stats, final BufferedImage scenic,
      final int background_rgb, final int aa, final int density) {
    final Ray ray = new Ray();
    final Hit hit = new Hit();
    final int[] stack = new int[64];
    final JitterRandom jitter = new JitterRandom();
    final Ray shadow_ray = new Ray();
    final Hit shadow_hit = new Hit();
    // The divisor comes from the pixellation (granularity) setting,
    // 1 to 5, plus one: 1x1 traces 1 in 2, 2x2 traces 1 in 3, and so on.
    // (Plus one so the default 1x1 still speckles instead of tracing
    // every pixel, which would look identical to the quality renderer.)
    // Very Sparse doubles the divisor again (density 2), so 1x1
    // traces 1 in 4, 2x2 traces 1 in 6, and so on.
    final int step = Math.max(1, RendererDelegator.pixellation);
    // Blank the tile with the background first: untraced pixels keep
    // it. In debug mode ("Show rendering details") skip the fill, as
    // in the coarse-to-fine path: the pixel array starts zeroed, so
    // untraced pixels stay black (Tim, 2026-12-13).
    final boolean debug =
        com.springie.render.modules.modern.RendererTileManager
            .show_active_tiles;
    if (!debug) {
      if (scenic == null) {
        java.util.Arrays.fill(pixels, 0xFF000000 | background_rgb);
      } else {
        int i = 0;
        for (int y = 0; y < height; y++) {
          for (int x = 0; x < width; x++) {
            camera.makeRay(x0 + x, y0 + y, ray);
            pixels[i++] = backgroundAt(scenic, background_rgb, ray,
                x0 + x, y0 + y);
          }
        }
      }
    }
    // One fresh random stream per tile render, so the traced subset
    // is re-chosen every frame: the speckle shimmers instead of
    // sitting still. (JUR is the house Random; seeded from nanoTime
    // so two renders in the same millisecond still differ.)
    final com.springie.utilities.random.JUR random =
        new com.springie.utilities.random.JUR(System.nanoTime());
    final int odds = (step + 1) * density;
    final int samples = aa * aa;
    for (int y = 0; y < height; y++) {
      final int sy = y0 + y;
      for (int x = 0; x < width; x++) {
        final int sx = x0 + x;
        // Trace this pixel with probability 1 / odds; the rest
        // keep the background fill.
        if (random.nextInt(odds) != 0) {
          continue;
        }
        final int idx = y * width + x;
        if (aa <= 1) {
          camera.makeRay(sx, sy, ray);
          hit.reset();
          if (intersectScene(ray, hit, bvh, rings, stack, stats)) {
            pixels[idx] = shade(ray, hit, bvh, stack, shadow_ray,
                shadow_hit, jitter, stats);
            if (stats != null) {
              stats.add(x, y);
            }
          }
          // Else a miss: the background fill stands.
        } else {
          long r = 0;
          long g = 0;
          long b = 0;
          boolean hit_any = false;
          // Seeded per pixel, so a render is deterministic run to run
          // and independent of tile boundaries.
          jitter.setSeed(sx * 73856093L ^ sy * 19349663L ^ 0x9E3779B9L);
          for (int sy2 = 0; sy2 < aa; sy2++) {
            for (int sx2 = 0; sx2 < aa; sx2++) {
              final double sub_x = sx + (sx2 + jitter.nextDouble()) / aa;
              final double sub_y = sy + (sy2 + jitter.nextDouble()) / aa;
              camera.makeRay(sub_x, sub_y, ray);
              hit.reset();
              final int sample_rgb;
              if (intersectScene(ray, hit, bvh, rings, stack, stats)) {
                sample_rgb = shade(ray, hit, bvh, stack, shadow_ray,
                    shadow_hit, jitter, stats);
                hit_any = true;
              } else {
                sample_rgb = backgroundAt(scenic, background_rgb, ray,
                    (int) Math.round(sub_x), (int) Math.round(sub_y));
              }
              r += (sample_rgb >> 16) & 0xFF;
              g += (sample_rgb >> 8) & 0xFF;
              b += sample_rgb & 0xFF;
            }
          }
          if (hit_any) {
            pixels[idx] = 0xFF000000 | (int) (r / samples) << 16
                | (int) (g / samples) << 8 | (int) (b / samples);
            if (stats != null) {
              stats.add(x, y);
            }
          }
          // Else every sub-ray missed: the background fill stands.
        }
      }
    }
  }

  /**
   * Pixellated tile rendering: one shade per px-by-px block, replicated
   * across the block. Blocks align to screen coordinates, so neighbouring
   * tiles agree on block boundaries and no seams appear. With
   * anti-aliasing off the block's top-left pixel is shaded; with it on,
   * the aa-by-aa stratified samples spread across the whole block.
   */
  private static void renderTilePixellated(final int x0, final int y0, final int width,
      int height, final RayCamera camera, final BVH bvh, final RTRing[] rings, final int[] pixels,
      HitStats stats, final BufferedImage scenic, final int background_rgb, final int px,
      int aa) {
    final Ray ray = new Ray();
    final Hit hit = new Hit();
    final int[] stack = new int[64];
    // One reusable jitter source per tile: reseeded per block with the
    // same seed the per-block Random used, so the sub-pixel rays are
    // bit-identical with none of the allocation.
    final JitterRandom jitter = new JitterRandom();
    // Scratch shadow-query instances, reused across the tile's pixels:
    // one tile is rendered by one worker thread, so these are thread-local
    // by construction.
    final Ray shadow_ray = new Ray();
    final Hit shadow_hit = new Hit();
    final int x1 = x0 + width;
    final int y1 = y0 + height;
    // Screen-aligned blocks: the first block may start before the tile.
    final int bx0 = (x0 / px) * px;
    final int by0 = (y0 / px) * px;
    final int samples = aa * aa;
    for (int by = by0; by < y1; by += px) {
      for (int bx = bx0; bx < x1; bx += px) {
        final int rgb;
        final boolean struck;
        if (aa <= 1) {
          camera.makeRay(bx, by, ray);
          hit.reset();
          if (intersectScene(ray, hit, bvh, rings, stack, stats)) {
            rgb = shade(ray, hit, bvh, stack, shadow_ray, shadow_hit, jitter, stats);
            struck = true;
          } else {
            rgb = backgroundAt(scenic, background_rgb, ray, bx, by);
            struck = false;
          }
        } else {
          long r = 0;
          long g = 0;
          long b = 0;
          boolean hit_any = false;
          // Seeded per block, like the per-pixel path, so a render is
          // deterministic run to run and independent of tile boundaries.
          jitter.setSeed(bx * 73856093L ^ by * 19349663L ^ 0x9E3779B9L);
          for (int sy = 0; sy < aa; sy++) {
            for (int sx = 0; sx < aa; sx++) {
              final double sub_x = bx + (sx + jitter.nextDouble()) * px / aa;
              final double sub_y = by + (sy + jitter.nextDouble()) * px / aa;
              camera.makeRay(sub_x, sub_y, ray);
              hit.reset();
              final int sample_rgb;
              if (intersectScene(ray, hit, bvh, rings, stack, stats)) {
                sample_rgb = shade(ray, hit, bvh, stack, shadow_ray, shadow_hit, jitter, stats);
                hit_any = true;
              } else {
                sample_rgb = backgroundAt(scenic, background_rgb, ray,
                    (int) Math.round(sub_x), (int) Math.round(sub_y));
              }
              r += (sample_rgb >> 16) & 0xFF;
              g += (sample_rgb >> 8) & 0xFF;
              b += sample_rgb & 0xFF;
            }
          }
          rgb = 0xFF000000 | (int) (r / samples) << 16
              | (int) (g / samples) << 8 | (int) (b / samples);
          struck = hit_any;
        }
        // Replicate the block colour across the tile.
        final int xs = Math.max(bx, x0);
        final int ys = Math.max(by, y0);
        final int xe = Math.min(bx + px, x1);
        final int ye = Math.min(by + px, y1);
        for (int y = ys; y < ye; y++) {
          final int row = (y - y0) * width;
          for (int x = xs; x < xe; x++) {
            pixels[row + (x - x0)] = rgb;
          }
        }
        if (struck && stats != null) {
          // The block hit: extend the hit box over the whole block.
          stats.add(xs - x0, ys - y0);
          stats.add(xe - 1 - x0, ye - 1 - y0);
        }
      }
    }
  }

  /**
   * The background colour for a missed ray: the flat background colour,
   * or the scenic grass/sky texture when it is enabled. The texture is
   * sampled pan-aware, so the background behaves like a world-fixed
   * backdrop: panning the view slides the grass blades across the
   * screen. Rays through the upper half of the screen (dy &lt; 0) take
   * the distant-sky parallax rate; the rest take the near-grass rate.
   */
  private static int backgroundAt(final BufferedImage scenic, final int background_rgb,
      Ray ray, final int sx, final int sy) {
    if (scenic == null) {
      return background_rgb;
    }
    return ScenicBackground.sampleWithPan(scenic, sx, sy, ray.dy < 0.0);
  }

  /**
   * Diffuse shading with optional shadows, a fill light, a glossy
   * sheen, specular highlights, and an optional Fresnel rim. Shadow
   * rays (towards LIGHT_*) are traced when RendererDelegator.shadows
   * is set; the fill, the sheen, the highlight and the rim are smooth
   * functions of the surface normal, so they can never speckle. Added
   * light rolls off softly towards 255 instead of clipping, so hot
   * spots keep their detail -- except the specular highlight, which
   * keeps its original hard clip and punches through to white.
   *
   * <p>Matches the default renderer: its [128, 255] brightness range, its
   * depth fog, and its packed-colour convention (0xRRGGBB -- red in the
   * high byte, despite some misleading local variable names in the
   * default renderer's colour code; byte positions are preserved all the
   * way to new Color(packed), so they are preserved here too).
   */
  private static int shade(final Ray ray, final Hit hit, final BVH bvh, final int[] stack,
      Ray shadow_ray, final Hit shadow_hit, final JitterRandom jitter,
      final HitStats stats) {
    if (hit.primitive.isUnlit()) {
      // Overlay indicators like the selection ring: flat colour at
      // full strength from any angle, fogged for depth like the
      // default renderer's depth-shaded selection circle.
      final double pz = ray.oz + ray.dz * hit.t;
      return 0xFF000000 | Fog.applyFog(hit.primitive.getColour(), (int) pz);
    }
    if (RendererDelegator.simple_lighting) {
      // Simple lighting (Tim, 2026-10-03): RGB point lights, viewport-
      // dependent. Nodes are flat; links and faces get one flat RGB
      // shade per primitive, computed at the primitive center
      // (deterministic, no flicker).
      final double pz = ray.oz + ray.dz * hit.t;
      final int fogged =
          Fog.applyFog(hit.primitive.getColour(), (int) pz);
      if (hit.primitive instanceof RTSphere) {
        final double ncx = ((RTSphere) hit.primitive).cx;
        final double ncy = ((RTSphere) hit.primitive).cy;
        final double ncz = ((RTSphere) hit.primitive).cz;
        final int amb = ambientBase();
        // N lights (Tim, 2026-10-04): accumulate each light's contribution
        // scaled by its color channels. Capped at the first four when
        // the "All lights in ray tracer" setting is off (Tim, 2026-12-11).
        double r_acc = 0.0;
        double g_acc = 0.0;
        double b_acc = 0.0;
        final int n_lights = effectiveLightCount();
        for (int li = 0; li < n_lights; li++) {
          final int pct = lightPct(li);
          if (pct <= 0) {
            continue;
          }
          final double ldx = lightPx(li) - ncx;
          final double ldy = lightPy(li) - ncy;
          final double ldz = lightPz(li) - ncz;
          final double ld = Math.sqrt(ldx * ldx + ldy * ldy + ldz * ldz);
          if (ld < 1e-9) {
            continue;
          }
          final double l_fall = 1.0 / (1.0 + (ld / LIGHT_FALLOFF_K) * (ld / LIGHT_FALLOFF_K));
          final double l_light = Math.min(1.0, l_fall * LIGHT_BRIGHTNESS * pct / 100.0 * pct / 100.0);
          final int col = lightColour(li);
          final int lr = (col >> 16) & 0xFF;
          final int lg = (col >> 8) & 0xFF;
          final int lb = col & 0xFF;
          r_acc += 159.0 * l_light * lr / 255.0;
          g_acc += 159.0 * l_light * lg / 255.0;
          b_acc += 159.0 * l_light * lb / 255.0;
        }
        final int nr_scaled = Math.min(255, amb + (int) r_acc);
        final int ng_scaled = Math.min(255, amb + (int) g_acc);
        final int nb_scaled = Math.min(255, amb + (int) b_acc);
        final int nr = (fogged >> 16) & 0xFF;
        final int ng = (fogged >> 8) & 0xFF;
        final int nb = fogged & 0xFF;
        final int nor = (nr * nr_scaled) >> 8;
        final int nog = (ng * ng_scaled) >> 8;
        final int nob = (nb * nb_scaled) >> 8;
        return 0xFF000000 | (nor << 16) | (nog << 8) | nob;
      }
      // Primitive center for the light distance/direction.
      final double pcx;
      final double pcy;
      final double pcz;
      final double ax;
      final double ay;
      final double az;
      final boolean is_cylinder;
      if (hit.primitive instanceof RTCylinder) {
        final RTCylinder cyl = (RTCylinder) hit.primitive;
        pcx = cyl.getCenterX();
        pcy = cyl.getCenterY();
        pcz = cyl.getCenterZ();
        ax = cyl.getAxisX();
        ay = cyl.getAxisY();
        az = cyl.getAxisZ();
        is_cylinder = true;
      } else if (hit.primitive instanceof RTEllipsoid) {
        final RTEllipsoid ell = (RTEllipsoid) hit.primitive;
        pcx = ell.getCenterX();
        pcy = ell.getCenterY();
        pcz = ell.getCenterZ();
        ax = ell.getAxisX();
        ay = ell.getAxisY();
        az = ell.getAxisZ();
        is_cylinder = true;
      } else {
        // Face: use hit position as center; normal from hit.
        pcx = ray.ox + ray.dx * hit.t;
        pcy = ray.oy + ray.dy * hit.t;
        pcz = ray.oz + ray.dz * hit.t;
        ax = hit.nx;
        ay = hit.ny;
        az = hit.nz;
        is_cylinder = false;
      }
      // Per-light brightness (Tim, 2026-12-11): one factor per light
      // in LightSource.lights, capped at the first four when the
      // "All lights in ray tracer" setting is off.
      final int n_lights = effectiveLightCount();
      final double[] factor = new double[n_lights];
      if (is_cylinder) {
        // Cable/strut: per-light brightness from axis angle to the
        // light direction, with distance falloff.
        for (int li = 0; li < n_lights; li++) {
          final double ldx = lightPx(li) - pcx;
          final double ldy = lightPy(li) - pcy;
          final double ldz = lightPz(li) - pcz;
          final double ld = Math.sqrt(ldx * ldx + ldy * ldy + ldz * ldz);
          final double l_dot = (ldx * ax + ldy * ay + ldz * az) / ld;
          final double l_fall = 1.0 / (1.0 + (ld / LIGHT_FALLOFF_K) * (ld / LIGHT_FALLOFF_K));
          factor[li] = Math.sqrt(Math.max(0.0, 1.0 - l_dot * l_dot))
              * Math.min(1.0, l_fall * LIGHT_BRIGHTNESS * lightPct(li) / 100.0);
        }
      } else {
        // Face (triangle): geometric normal is constant; dot with each
        // light direction from the face center.
        for (int li = 0; li < n_lights; li++) {
          final double ldx = lightPx(li) - pcx;
          final double ldy = lightPy(li) - pcy;
          final double ldz = lightPz(li) - pcz;
          final double ld = Math.sqrt(ldx * ldx + ldy * ldy + ldz * ldz);
          final double l_fall = 1.0 / (1.0 + (ld / LIGHT_FALLOFF_K) * (ld / LIGHT_FALLOFF_K));
          factor[li] = Math.max(0.0, Math.min(1.0,
              (ax * ldx + ay * ldy + az * ldz) / ld))
              * Math.min(1.0, l_fall * LIGHT_BRIGHTNESS * lightPct(li) / 100.0);
        }
      }
      // Half-to-full brightness per channel.
      // Light colors (Tim, 2026-10-04): each light's factor is scaled
      // by its color channels.
      final int amb2 = ambientBase();
      int r_sum = amb2;
      int g_sum = amb2;
      int b_sum = amb2;
      for (int li = 0; li < n_lights; li++) {
        final int col = lightColour(li);
        r_sum += (int) (159.0 * factor[li] * ((col >> 16) & 0xFF) / 255);
        g_sum += (int) (159.0 * factor[li] * ((col >> 8) & 0xFF) / 255);
        b_sum += (int) (159.0 * factor[li] * (col & 0xFF) / 255);
      }
      final int r_scaled = Math.min(255, r_sum);
      final int g_scaled = Math.min(255, g_sum);
      final int b_scaled = Math.min(255, b_sum);
      final int r = (fogged >> 16) & 0xFF;
      final int g = (fogged >> 8) & 0xFF;
      final int b = fogged & 0xFF;
      final int or = (r * r_scaled) >> 8;
      final int og = (g * g_scaled) >> 8;
      final int ob = (b * b_scaled) >> 8;
      return 0xFF000000 | (or << 16) | (og << 8) | ob;
    }

    // RGB point-light diffuse (Tim, 2026-10-03): three colored lights
    // near the top, intensity falls off with distance.
    final double px = ray.ox + ray.dx * hit.t;
    final double py = ray.oy + ray.dy * hit.t;
    final double pz_light = ray.oz + ray.dz * hit.t;
    // Per-light direction, distance, dot and falloff (Tim, 2026-12-11):
    // one entry per light in LightSource.lights, capped at the first
    // four when the "All lights in ray tracer" setting is off.
    final int n_lights = effectiveLightCount();
    final double[] light_x = new double[n_lights];
    final double[] light_y = new double[n_lights];
    final double[] light_z = new double[n_lights];
    final double[] light_dist = new double[n_lights];
    final double[] light_dot = new double[n_lights];
    final double[] light_fall = new double[n_lights];
    final double[] light_shadow = new double[n_lights];
    for (int li = 0; li < n_lights; li++) {
      final double lx = lightPx(li) - px;
      final double ly = lightPy(li) - py;
      final double lz = lightPz(li) - pz_light;
      final double ld = Math.sqrt(lx * lx + ly * ly + lz * lz);
      double dot = (hit.nx * lx + hit.ny * ly + hit.nz * lz) / ld;
      if (dot < 0.0) {
        dot = -dot;
      }
      if (dot > 1.0) {
        dot = 1.0;
      }
      light_x[li] = lx;
      light_y[li] = ly;
      light_z[li] = lz;
      light_dist[li] = ld;
      light_dot[li] = dot;
      light_fall[li] = 1.0 / (1.0 + (ld / LIGHT_FALLOFF_K) * (ld / LIGHT_FALLOFF_K));
      light_shadow[li] = 1.0;
    }

    // Per-light shadows from the RGB point lights (Tim, 2026-10-03).
    // Each light gets its own shadow factor (1.0 = lit, 0.0 = shadowed);
    // soft shadows give fractional penumbras.
    if (RendererDelegator.shadows) {
      for (int li = 0; li < n_lights; li++) {
        light_shadow[li] = shadowFactor(ray, hit, bvh, stack, shadow_ray, shadow_hit,
            lightPx(li), lightPy(li), lightPz(li), jitter, px, py, pz_light,
            stats);
        light_dot[li] *= light_shadow[li];
      }
    }
    // Ambient occlusion (Tim, 2026-10-03): short hemisphere rays darken
    // crevices. Scales the diffuse; specular and fill are unaffected.
    if (RendererDelegator.ambient_occlusion) {
      final int ao_rays = 8;
      int ao_hits = 0;
      for (int i = 0; i < ao_rays; i++) {
        double dx = jitter.nextDouble() * 2.0 - 1.0;
        double dy = jitter.nextDouble() * 2.0 - 1.0;
        double dz = jitter.nextDouble() * 2.0 - 1.0;
        final double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-12) {
          continue;
        }
        dx /= len;
        dy /= len;
        dz /= len;
        // Flip into the hemisphere around the normal.
        if (dx * hit.nx + dy * hit.ny + dz * hit.nz < 0.0) {
          dx = -dx;
          dy = -dy;
          dz = -dz;
        }
        shadow_ray.ox = px + hit.nx;
        shadow_ray.oy = py + hit.ny;
        shadow_ray.oz = pz_light + hit.nz;
        shadow_ray.setDirection(dx, dy, dz);
        shadow_hit.reset();
        if (stats != null) {
          stats.secondary_rays++;
        }
        // Only nearby geometry occludes (50000 fixed-point units).
        if (bvh.intersect(shadow_ray, shadow_hit, stack)
            && shadow_hit.t < 50000.0) {
          ao_hits++;
        }
      }
      final double ao = 1.0 - 0.5 * ((double) ao_hits / ao_rays);
      for (int li = 0; li < n_lights; li++) {
        light_dot[li] *= ao;
      }
    }
    final int amb3 = ambientBase();
    // Light colors (Tim, 2026-10-04): scale each light's contribution
    // by its color channels.
    int r_sum = amb3;
    int g_sum = amb3;
    int b_sum = amb3;
    for (int li = 0; li < n_lights; li++) {
      final double l = Math.min(1.0, light_dot[li] * light_fall[li] * LIGHT_BRIGHTNESS
          * lightPct(li) / 100.0);
      final int col = lightColour(li);
      r_sum += (int) (159.0 * l * ((col >> 16) & 0xFF) / 255);
      g_sum += (int) (159.0 * l * ((col >> 8) & 0xFF) / 255);
      b_sum += (int) (159.0 * l * (col & 0xFF) / 255);
    }
    final int r_white = Math.min(255, r_sum);
    final int g_white = Math.min(255, g_sum);
    final int b_white = Math.min(255, b_sum);

    final double pz = ray.oz + ray.dz * hit.t;
    final int fogged = Fog.applyFog(hit.primitive.getColour(), (int) pz);

    final int r = (fogged >> 16) & 0xFF;
    final int g = (fogged >> 8) & 0xFF;
    final int b = fogged & 0xFF;
    int or = (r * r_white) >> 8;
    int og = (g * g_white) >> 8;
    int ob = (b * b_white) >> 8;

    // RGB specular reflections (Tim, 2026-10-03): the glossy sheen
    // and specular highlight are computed per light, so they show
    // the light's color. Each is scaled by its light's shadow factor.
    // Quality mode only.
    {
      // Sheen per channel, soft-added light by light (Tim, 2026-12-11):
      // each light's sheen is tinted by its color channels, like the
      // diffuse. Highlights are summed per channel and hard-clipped
      // once at the end, as before.
      int r_highlight_sum = 0;
      int g_highlight_sum = 0;
      int b_highlight_sum = 0;
      if (RendererDelegator.glossiness_enabled
          || RendererDelegator.specular_enabled) {
        for (int li = 0; li < n_lights; li++) {
          // Normalized direction toward this light (from diffuse above).
          final double lobe = lobeCosineFor(ray, hit,
              light_x[li] / light_dist[li], light_y[li] / light_dist[li],
              light_z[li] / light_dist[li]);
          final int sheen = RendererDelegator.glossiness_enabled
              ? (int) (lobeValue(lobe, RendererDelegator.glossiness, 8.0)
                  * light_fall[li] * LIGHT_BRIGHTNESS * lightPct(li) / 100.0
                  * light_shadow[li])
              : 0;
          final int highlight = RendererDelegator.specular_enabled
              ? (int) (lobeValue(lobe, RendererDelegator.specular, 32.0)
                  * light_fall[li] * LIGHT_BRIGHTNESS * lightPct(li) / 100.0
                  * light_shadow[li])
              : 0;
          final int col = lightColour(li);
          or = softAdd(or, (sheen * ((col >> 16) & 0xFF)) / 255);
          og = softAdd(og, (sheen * ((col >> 8) & 0xFF)) / 255);
          ob = softAdd(ob, (sheen * (col & 0xFF)) / 255);
          r_highlight_sum += (highlight * ((col >> 16) & 0xFF)) / 255;
          g_highlight_sum += (highlight * ((col >> 8) & 0xFF)) / 255;
          b_highlight_sum += (highlight * (col & 0xFF)) / 255;
        }
      }
      final int rim = fresnelRim(ray, hit);
      or = softAdd(or, rim);
      og = softAdd(og, rim);
      ob = softAdd(ob, rim);
      // The specular highlight keeps its original hard clip: at full
      // strength it punches through instead of rolling off softly.
      or = Math.min(255, or + r_highlight_sum);
      og = Math.min(255, og + g_highlight_sum);
      ob = Math.min(255, ob + b_highlight_sum);
    }

    // Single-bounce reflections on nodes only (Tim, 2026-10-03).
    if (RendererDelegator.reflections_enabled
        && hit.primitive instanceof RTSphere) {
      // Reflection direction: R = D - 2*(D·N)*N.
      final double d_dot_n = ray.dx * hit.nx + ray.dy * hit.ny + ray.dz * hit.nz;
      final double rx = ray.dx - 2.0 * d_dot_n * hit.nx;
      final double ry = ray.dy - 2.0 * d_dot_n * hit.ny;
      final double rz = ray.dz - 2.0 * d_dot_n * hit.nz;
      // Reuse the shadow scratch ray (shadows are done by now).
      shadow_ray.ox = px + hit.nx;
      shadow_ray.oy = py + hit.ny;
      shadow_ray.oz = pz_light + hit.nz;
      shadow_ray.setDirection(rx, ry, rz);
      shadow_hit.reset();
      if (stats != null) {
        stats.secondary_rays++;
      }
      if (bvh.intersect(shadow_ray, shadow_hit, stack) && shadow_hit.primitive != null) {
        // Single bounce: flat base color of what we hit, fogged.
        final double rpx = shadow_ray.ox + shadow_ray.dx * shadow_hit.t;
        final double rpy = shadow_ray.oy + shadow_ray.dy * shadow_hit.t;
        final double rpz = shadow_ray.oz + shadow_ray.dz * shadow_hit.t;
        final int refl_fogged = Fog.applyFog(shadow_hit.primitive.getColour(), (int) rpz);
        final int rr = (refl_fogged >> 16) & 0xFF;
        final int rg = (refl_fogged >> 8) & 0xFF;
        final int rb = refl_fogged & 0xFF;
        // 30% reflection, 70% base.
        or = (int) (or * 0.7 + rr * 0.3);
        og = (int) (og * 0.7 + rg * 0.3);
        ob = (int) (ob * 0.7 + rb * 0.3);
      }
    }

    return 0xFF000000 | (or << 16) | (og << 8) | ob;
  }

  /**
   * Adds white light with a soft shoulder instead of a hard clip at
   * 255: small adds behave linearly, large ones asymptote to 255, so
   * hot spots keep their detail instead of blowing out to flat white.
   */
  private static int softAdd(final int base, final int add) {
    if (add <= 0) {
      return base;
    }
    if (base >= 255) {
      return 255;
    }
    return 255 - (255 - base) * 255 / (255 + add);
  }

  /**
   * True when something blocks the light from the hit point. The ray is
   * nudged off the surface towards the light so it does not shadow
   * itself.
   */
  /**
   * Shadow factor for one point light (Tim, 2026-10-03): 1.0 = fully lit,
   * 0.0 = fully shadowed. For hard shadows a single ray gives a binary
   * result; for soft shadows multiple jittered rays give a fractional
   * penumbra. The ray is only blocked by occluders closer than the light.
   */
  private static double shadowFactor(final Ray ray, final Hit hit, final BVH bvh,
      final int[] stack, final Ray shadow_ray, final Hit shadow_hit,
      final double lightX, final double lightY, final double lightZ,
      final JitterRandom jitter, final double px, final double py, final double pz,
      final HitStats stats) {
    final int rays = RendererDelegator.soft_shadows ? 4 : 1;
    int unblocked = 0;
    for (int i = 0; i < rays; i++) {
      // Jitter the light position for soft shadows (area light approx).
      double jx = lightX;
      double jy = lightY;
      double jz = lightZ;
      if (RendererDelegator.soft_shadows) {
        // Radius in fixed-point units (~78 pixels): the penumbra size.
        final double radius = 20000.0;
        jx += (jitter.nextDouble() * 2.0 - 1.0) * radius;
        jy += (jitter.nextDouble() * 2.0 - 1.0) * radius;
        jz += (jitter.nextDouble() * 2.0 - 1.0) * radius;
      }
      double dx = jx - px;
      double dy = jy - py;
      double dz = jz - pz;
      final double dist_to_light = Math.sqrt(dx * dx + dy * dy + dz * dz);
      if (dist_to_light < 1e-12) {
        unblocked++;
        continue;
      }
      dx /= dist_to_light;
      dy /= dist_to_light;
      dz /= dist_to_light;
      // Offset along the normal to avoid self-intersection.
      final double toward_light = hit.nx * dx + hit.ny * dy + hit.nz * dz;
      final double side = toward_light > 0.0 ? 1.0 : -1.0;
      shadow_ray.ox = px + side * hit.nx;
      shadow_ray.oy = py + side * hit.ny;
      shadow_ray.oz = pz + side * hit.nz;
      shadow_ray.setDirection(dx, dy, dz);
      shadow_hit.reset();
      if (stats != null) {
        stats.secondary_rays++;
      }
      if (bvh.intersect(shadow_ray, shadow_hit, stack)) {
        // Blocked only if the occluder is closer than the light.
        if (shadow_hit.t >= dist_to_light) {
          unblocked++;
        }
      } else {
        unblocked++;
      }
    }
    return (double) unblocked / rays;
  }

  private static boolean inShadow(final Ray ray, final Hit hit, final BVH bvh,
      int[] stack, final Ray shadow_ray, final Hit shadow_hit,
      final HitStats stats) {
    final double px = ray.ox + ray.dx * hit.t;
    final double py = ray.oy + ray.dy * hit.t;
    final double pz = ray.oz + ray.dz * hit.t;
    final double toward_light = hit.nx * LIGHT_X + hit.ny * LIGHT_Y
        + hit.nz * LIGHT_Z;
    final double side = toward_light > 0.0 ? 1.0 : -1.0;
    // Scratch instances owned by the calling tile (one tile per worker
    // thread), so the shadow query allocates nothing per pixel.
    shadow_ray.ox = px + side * hit.nx;
    shadow_ray.oy = py + side * hit.ny;
    shadow_ray.oz = pz + side * hit.nz;
    shadow_ray.setDirection(LIGHT_X, LIGHT_Y, LIGHT_Z);
    shadow_hit.reset();
    if (stats != null) {
      stats.secondary_rays++;
    }
    return bvh.intersect(shadow_ray, shadow_hit, stack);
  }

  /**
   * Halfway-vector cosine for a given light direction (not the fixed
   * white light), shared by the glossy sheen and the specular highlight.
   */
  private static double lobeCosineFor(final Ray ray, final Hit hit,
      final double lx, final double ly, final double lz) {
    // Halfway between the light direction and the view direction.
    final double hx = lx - ray.dx;
    final double hy = ly - ray.dy;
    final double hz = lz - ray.dz;
    final double length = Math.sqrt(hx * hx + hy * hy + hz * hz);
    if (length < 1e-12) {
      return 0.0;
    }
    // Double-sided like the diffuse (Tim, 2026-10-04): take the abs so
    // front faces get highlights even if the light is behind.
    final double cosine = Math.abs(hit.nx * hx + hit.ny * hy + hit.nz * hz)
        / length;
    return cosine > 0.0 ? cosine : 0.0;
  }

  private static double lobeCosine(final Ray ray, final Hit hit) {
    // Halfway between the light direction and the view direction.
    final double hx = LIGHT_X - ray.dx;
    final double hy = LIGHT_Y - ray.dy;
    final double hz = LIGHT_Z - ray.dz;
    final double length = Math.sqrt(hx * hx + hy * hy + hz * hz);
    if (length < 1e-12) {
      return 0.0;
    }
    // Double-sided like the diffuse (Tim, 2026-10-04).
    final double cosine = Math.abs(hit.nx * hx + hit.ny * hy + hit.nz * hz)
        / length;
    return cosine > 0.0 ? cosine : 0.0;
  }

  /**
   * Shared lobe math: the halfway-vector cosine raised to the given
   * exponent and scaled by the 0-100 strength. A small exponent gives a
   * broad satin sheen, a large one a tight sparkle. Pure shading -- no
   * rays, so the result is always smooth.
   */
  private static int lobeValue(final double cosine, final int strength,
      double exponent) {
    if (cosine <= 0.0 || strength <= 0) {
      return 0;
    }
    return (int) (255.0 * Math.pow(cosine, exponent) * strength / 100.0);
  }

  /**
   * The Fresnel rim: a view-dependent brightness that follows Schlick's
   * approximation of real reflectivity -- nothing when the surface faces
   * the viewer head-on, rising with the fifth power of the grazing angle
   * to the full configured strength at the silhouette. Returns the 0-255
   * white to add, or 0 when fresnel is off. Pure shading -- no rays, so the
   * result is always smooth.
   */
  private static int fresnelRim(final Ray ray, final Hit hit) {
    if (!RendererDelegator.fresnel_enabled) {
      return 0;
    }
    final int strength = RendererDelegator.fresnel;
    if (strength <= 0) {
      return 0;
    }
    // Cosine between the surface normal and the view direction (the ray
    // points into the scene, so the view direction is its negation).
    // The normal faces the camera on every hit, so this is in [0, 1].
    double cosine = -(hit.nx * ray.dx + hit.ny * ray.dy + hit.nz * ray.dz);
    if (cosine < 0.0) {
      cosine = 0.0;
    } else if (cosine > 1.0) {
      cosine = 1.0;
    }
    final double facing = 1.0 - cosine;
    final double schlick = facing * facing * facing * facing * facing;
    return (int) (strength * 2.55 * schlick);
  }
}
