// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;
import com.springie.elements.faces.Face;
import com.springie.elements.faces.FaceManager;
import com.springie.elements.links.Link;
import com.springie.elements.links.LinkManager;
import com.springie.elements.nodes.Node;
import com.springie.elements.nodes.NodeManager;
import com.springie.geometry.Coords;
import com.springie.render.RectangleInt;
import com.springie.render.RendererDelegator;
import com.springie.render.ScenicBackground;
import com.springie.render.modules.ModularRendererBase;
import com.springie.render.modules.modern.RendererTileManager;
import com.springie.world.World;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * A ray-traced renderer that lives alongside the default renderer.
 *
 * <p>It renders into the same tile tiles as the default renderer
 * (RendererTileManager.divisor blocks), one tile per worker thread.
 * Finished tiles are stored, not displayed: only when every tile of a
 * frame is done is the whole frame blitted to the screen at once, so
 * the user never sees a half-rendered frame.
 *
 * <p>The camera reproduces the default renderer's projection exactly (see
 * RayCamera), so the model appears at the same size and from the same
 * angle. Nodes are spheres, links are stretched spheres (ellipsoids), faces are opaque
 * triangle fans. Selection shows as a colour change only.
 *
 * <p>A frame renders a snapshot of the model: while a frame is in progress
 * repaints keep displaying the last complete frame, and a new frame
 * starts once the previous one completes. Each tile is re-traced only
 * where it needs to be: before a frame starts the renderer walks the
 * model's nodes, links, and faces, projecting each element's screen
 * rectangle and unioning it into every tile it touches, producing one
 * dirty rectangle per tile (empty when the tile holds no geometry).
 * This is the same RectangleInt algebra the polygon renderer uses for
 * its tiles (see RendererTile): the worker re-traces only the dirty
 * rectangle -- a sub-rectangle of the tile -- unioned with the tile's
 * dirty rectangle from the previous frame (the whole tile for one
 * frame after a global effect like shadows or a background recolour),
 * so pixels where geometry used to be are repainted too. A tile that
 * was empty last frame and is still empty is not re-traced at all: its
 * pixels are background, which cannot have changed, so a small model
 * on a big canvas fires no rays into the blank tiles. Within a traced
 * rectangle, coarse-to-fine fills uniform blocks from their corner
 * samples, and the occupancy grid (the same element boxes marked into
 * 8x8 screen cells) lets it skip blocks no element can touch with
 * zero rays. With shadows or the scenic background on, or when the
 * background colour changed, every tile re-renders in full.
 */
public class ModularRendererRaytraced implements ModularRendererBase {
  private static final ExecutorService POOL = Executors.newFixedThreadPool(
      Math.max(2, Runtime.getRuntime().availableProcessors()),
      new ThreadFactory() {
        public Thread newThread(final Runnable job) {
          final Thread thread = new Thread(job, "raytraced-tile");
          thread.setDaemon(true);
          return thread;
        }
      });

  static final class Tile {
    final int x0, y0, width, height;

    // The tile currently being rendered (staging): replaced by the worker
    // when its tile finishes.
    volatile BufferedImage image;

    // The staged image's rectangle (screen coordinates, inclusive): the
    // worker re-traces the tile's dirty rectangle unioned with the
    // tile's dirty rectangle from the previous frame (see last_dirty),
    // so the image covers (rx0, ry0)..(rx1, ry1), a sub-rectangle of
    // the tile -- the whole tile on a render-all frame. Empty
    // (rx0 > rx1) until the tile's first frame is started. Written by
    // the thread starting the frame before any task is submitted --
    // hence visible to the workers -- and read by publishFrame after
    // observing done, like image and stats.
    int rx0, ry0, rx1, ry1;

    // The true dirty rectangle of the last frame this tile was staged
    // for -- or the whole tile when that frame was forced whole by a
    // global effect (shadows, scenic background, background recolour)
    // or a degenerate walk, which make every pixel suspect. The next
    // frame re-traces the union of its dirty rectangle and this one, so
    // pixels where geometry used to be are repainted too -- the same
    // idea as the polygon renderer's tile.union. Empty until the tile's
    // first staged frame; untouched while the tile is skipped.
    final RectangleInt last_dirty =
        new RectangleInt(Integer.MAX_VALUE, Integer.MAX_VALUE,
            Integer.MIN_VALUE, Integer.MIN_VALUE);

    volatile boolean done;

    // Hit statistics for the staged image, written by the worker before
    // done is set. Read only by the thread that observes every tile done.
    Raytracer.HitStats stats;

    // Whether this tile is being re-traced by the current frame
    // (Tim, 2026-12-13, ray counter): a skipped tile keeps its
    // previous frame's stats for the overlay, so publishFrame must
    // only sum the ray counts of tiles traced this frame, or retained
    // tiles would be counted again every frame. Written by the
    // thread starting the frame, before any task is submitted.
    boolean traced_this_frame = true;

    // The last complete frame: the only thing repaint() ever draws. A
    // single volatile write publishes the whole snapshot atomically.
    volatile ShownTile shown;

    Tile(int x0, int y0, int width, int height) {
      this.x0 = x0;
      this.y0 = y0;
      this.width = width;
      this.height = height;
      this.rx0 = Integer.MAX_VALUE;
      this.ry0 = Integer.MAX_VALUE;
      this.rx1 = Integer.MIN_VALUE;
      this.ry1 = Integer.MIN_VALUE;
    }
  }

  /**
   * One tile of a complete frame: its image plus, for the "show active
   * tiles" overlay, whether any ray hit geometry and the content rectangle
   * (screen coordinates, inclusive) those hits covered.
   */
  static final class ShownTile {
    final BufferedImage image;

    // Screen coordinates of the image's top-left corner: the dirty
    // rectangle the worker re-traced, a sub-rectangle of the tile.
    final int rx0, ry0;

    final boolean active;

    final int min_x, min_y, max_x, max_y;

    ShownTile(BufferedImage image, int rx0, int ry0, boolean active,
        int min_x, int min_y, int max_x, int max_y) {
      this.image = image;
      this.rx0 = rx0;
      this.ry0 = ry0;
      this.active = active;
      this.min_x = min_x;
      this.min_y = min_y;
      this.max_x = max_x;
      this.max_y = max_y;
    }
  }

  private Tile[] tiles;

  private int canvas_width = -1;

  private int canvas_height = -1;

  private boolean last_show_tiles;

  private volatile long frame_id;

  // Per-tile emptiness from the last started frame: true = the tile held
  // no geometry. A tile that was empty and is still empty is not
  // re-traced. Null until the first frame is started.
  private boolean[] tile_empty;

  // The occupancy grid built by the last computeDirtyRects walk
  // (Tim, 2026-12-13): which 8x8 screen cells any element's box
  // touches. Null when the setting is off or the walk was degenerate;
  // tile workers then trace exactly as before the grid existed.
  private OccupancyGrid occupancy_grid;

  // Background colour the last frame was rendered with: recolouring the
  // background changes even empty tiles' pixels, so it forces every tile
  // to re-trace.
  private int last_background_rgb;

  // Effective tile columns per row (degenerate zero-area tiles dropped),
  // for mapping a screen rectangle to tile indexes.
  private int tile_nx;

  private volatile boolean frame_done = true;

  // The composed frame: background plus every published tile, blitted to
  // the screen in one drawImage. Repaints never touch the screen with a
  // clear or a half-drawn tile set, so there is no black flash between
  // frames -- new tiles are painted over the old frame offscreen, and
  // the result appears whole.
  private BufferedImage frame_image;

  // Set by the worker that publishes a frame; the next repaint
  // re-composites frame_image and clears it.
  private volatile boolean frame_staged;

  /** Was the drag box active last frame? (Tim, 2026-10-04) */
  private boolean was_drag_box_active = false;

  /** Was a light moved since the last blit? (Tim, 2026-10-04): persists
   * until the blit, unlike LightSource.light_moved which is cleared
   * when the re-trace starts. */
  private boolean light_moved_since_blit = false;

  // The skip set of the frame currently being composited: null when that
  // frame re-traced every tile, otherwise true = the tile was skipped.
  // Written when a frame is started, read when it is composited, so the
  // composite paints only the tiles the frame actually re-traced.
  private volatile boolean[] staged_skip;

  public void resize(final int x, final int y) {
    this.tiles = null;
  }

  public void reset() {
    this.tiles = null;
    this.frame_done = true;
  }

  /**
   * Holds the model while a frame is rendering: every model state is
   * rendered exactly once, in order, and the animation runs at render
   * speed instead of skipping states to stay real-time. Released when
   * the renderer is no longer current, so a mid-frame renderer switch
   * cannot freeze the model.
   */
  @Override
  public boolean holdModelForFrame() {
    return !this.frame_done
        && RendererDelegator.renderer == this;
  }

  /**
   * A finished frame sets frame_staged (and frame_done, which releases
   * the hold) before asking for a repaint, so a staged frame is never
   * skipped: while a frame is still being traced there is simply
   * nothing new to show.
   */
  @Override
  public boolean hasStagedFrame() {
    return this.frame_staged;
  }


  public void repaint(final Graphics graphics, final NodeManager manager) {
    final int width = Coords.x_pixels;
    final int height = Coords.y_pixels;
    final boolean show_tiles = RendererTileManager.show_tiles;
    if (this.tiles == null || width != this.canvas_width
        || height != this.canvas_height || show_tiles != this.last_show_tiles) {
      buildTiles(width, height, show_tiles);
    }

    // Compose the staged frame over the persistent frame image, then
    // blit only what changed to the screen. A frame that re-traced
    // every tile gets a fresh full-canvas composite and a full blit; a
    // partial frame paints its re-traced tiles' snapshots and blits just
    // those rectangles; when nothing was re-traced nothing is blitted at
    // all -- the screen already shows this frame, so screen-space
    // overlays (like the boundary-box dots) survive there, exactly like
    // the polygon renderer's dirty tiles. The composite runs before the
    // next frame starts, so the staged skip set still describes the
    // frame being composited.
    if (this.frame_image == null) {
      this.frame_image =
          new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
      this.frame_staged = true;
    }
    if (this.frame_staged) {
      // The drag box is drawn as a screen-space overlay AFTER the blit,
      // not into the frame composite. It never touches the tiles, so no
      // re-tracing is needed (Tim, 2026-10-04). When the box is active,
      // force a full blit: the partial path would leave the old box
      // pixels on screen.
      final boolean drag_box = isDragBoxActive();
      // Force full blit while dragging, plus one more after the drag
      // ends to erase the last box (Tim, 2026-10-04). Also force full
      // blit when a light moved (Tim, 2026-10-04): the light dots are
      // drawn on the screen (not in the frame), so a partial blit
      // leaves the old dot behind as a trail. Uses
      // light_moved_since_blit (persists until the blit) not
      // LightSource.light_moved (cleared when the re-trace starts).
      final boolean full_blit = this.staged_skip == null || drag_box
          || was_drag_box_active || this.light_moved_since_blit;
      // Capture before the update: the clear needs "was active".
      // Also clear when a light moved (Tim, 2026-10-04): the dots are
      // screen-space overlays, like the box.
      final boolean box_needs_erase = drag_box || was_drag_box_active
          || this.light_moved_since_blit;
      was_drag_box_active = drag_box;
      this.light_moved_since_blit = false;
      if (full_blit) {
        this.frame_image = compositeFrame(this.tiles, width, height);
        graphics.drawImage(this.frame_image, 0, 0, null);
      } else {
        final Graphics g2 = this.frame_image.getGraphics();
        try {
          final Tile[] ctiles = this.tiles;
          for (int i = 0; i < ctiles.length; i++) {
            if (!this.staged_skip[i]) {
              final ShownTile shown = ctiles[i].shown;
              if (shown != null) {
                // Paint the re-traced rectangle into the composite...
                g2.drawImage(shown.image, shown.rx0, shown.ry0, null);
                // ...and blit only that rectangle to the screen.
                final int rx1 = shown.rx0 + shown.image.getWidth();
                final int ry1 = shown.ry0 + shown.image.getHeight();
                graphics.drawImage(this.frame_image, shown.rx0, shown.ry0,
                    rx1, ry1, shown.rx0, shown.ry0, rx1, ry1, null);
              }
            }
          }
        } finally {
          g2.dispose();
        }
      }
      // Overlay the drag box on the screen (not in the frame image).
      if (isDragBoxActive()) {
        drawDragBox(graphics);
      }
      this.frame_staged = false;
    }

    if (this.frame_done) {
      // Each tile's dirty rectangle: the union of every element's
      // screen box clipped to the tile, the same RectangleInt algebra
      // the polygon renderer uses for its tiles. A tile that was empty
      // last frame and is still empty keeps its published snapshot: its
      // pixels are background, which cannot have changed. Shadows can
      // fall into tiles no element touches, the scenic background pans
      // with the view, and a recolour changes every background pixel,
      // so any of those re-traces the whole canvas. The rectangles
      // already include the pixellation bleed margin (see
      // markTilesDirty), so an empty tile is truly background-only.
      final RectangleInt[] dirty = computeDirtyRects(manager);
      final int background_rgb =
          0xFF000000 | RendererDelegator.color_background_number;
      final boolean background_changed =
          background_rgb != this.last_background_rgb;
      this.last_background_rgb = background_rgb;
      final boolean[] last_empty = this.tile_empty;
      // A global effect makes every pixel suspect, so the frame covers
      // whole tiles; the per-tile memory of what was dirty then holds
      // the whole tile for exactly one frame, and tracing converges
      // back to the tight rectangles on the frame after.
      // Simple lighting bypasses shadows, so they don't make the frame
      // global in fast mode. (The scenic background and background
      // colour changes still do.) (Tim, 2026-10-03)
      final boolean global = RendererDelegator.shadows
              && !RendererDelegator.simple_lighting
          || RendererDelegator.scenic_background || background_changed
          || com.springie.render.modules.modern.LightSource.light_moved;
      // Remember for the blit: the flag is cleared now, but the blit
      // needs to know a light moved (to erase the old dot).
      // (Tim, 2026-10-04)
      if (com.springie.render.modules.modern.LightSource.light_moved) {
        this.light_moved_since_blit = true;
      }
      // Clear the flag: this frame re-traces for the moved light.
      com.springie.render.modules.modern.LightSource.light_moved = false;
      final boolean render_all =
          dirty == null || last_empty == null || global;
      final Tile[] tiles = this.tiles;
      final boolean[] skip;
      final boolean[] now_empty;
      if (dirty == null) {
        now_empty = null;
      } else {
        now_empty = new boolean[dirty.length];
        for (int i = 0; i < dirty.length; i++) {
          now_empty[i] = dirty[i].isEmpty();
        }
      }
      if (render_all) {
        skip = null;
      } else {
        skip = new boolean[dirty.length];
        for (int i = 0; i < skip.length; i++) {
          skip[i] = last_empty[i] && now_empty[i];
        }
      }
      // Remember which tiles this frame re-traces so the composite
      // paints only those snapshots over the persistent frame image.
      this.staged_skip = skip;
      startFrame(manager, skip, dirty, global);
      if (now_empty != null) {
        this.tile_empty = now_empty;
      }
    }

    // The staged frame was blitted (wholly or by tile rectangle) in the
    // composite block above; when nothing was staged the screen already
    // shows this frame, so nothing is painted here.

    // "Show tiles": grid lines at tile boundaries, drawn as a screen
    // overlay (Tim, 2026-10-04). Tiles now cover the canvas with no gaps.
    // Drawn BEFORE the red active-tile outlines so the red stays on top
    // (Tim, 2026-10-04: the black lines were overwriting the red boxes).
    // With "one big tile" there's just one tile, so no grid lines
    // (Tim, 2026-10-04: the divisor grid was misleading).
    if (RendererTileManager.show_tiles && !RendererTileManager.one_big_tile) {
      final int divisor = RendererTileManager.divisor;
      final int w = this.canvas_width;
      final int h = this.canvas_height;
      graphics.setColor(Color.BLACK);
      // 1px lines via fillRect (Tim, 2026-10-05): drawLine was
      // rendering 2px wide.
      for (int x = 0; x < w; x += divisor) {
        graphics.fillRect(x, 0, 1, h);
      }
      for (int y = 0; y < h; y += divisor) {
        graphics.fillRect(0, y, w, 1);
      }
      // Show details: red line inside the black tile border (Tim,
      // 2026-10-05).
      if (RendererTileManager.show_active_tiles) {
        graphics.setColor(Color.RED);
        for (int x = 0; x < w; x += divisor) {
          for (int y = 0; y < h; y += divisor) {
            graphics.drawRect(x + 2, y + 2, divisor - 5, divisor - 5);
          }
        }
      }
    }

    final boolean show_active = RendererTileManager.show_active_tiles;
    final Tile[] tiles = this.tiles;
    for (int i = 0; i < tiles.length; i++) {
      final ShownTile shown = tiles[i].shown;
      // "Show active tiles": red outline around the content rectangle of
      // every tile holding geometry, drawn on the screen graphics after
      // the tile pixels (not baked into the tiles), so toggling the
      // option needs no re-render.
      if (show_active && shown != null && shown.active) {
        graphics.setColor(Color.RED);
        graphics.drawRect(shown.min_x, shown.min_y,
            shown.max_x - shown.min_x, shown.max_y - shown.min_y);
      }
    }
  }

  /**
   * Composes one whole frame offscreen: the background first (with "show
   * tiles" the tiles are shrunk by a margin, so the gutters between them
   * show the background as black grid lines, exactly like the default
   * renderer), then every published tile painted over it. Tiles with no
   * published snapshot yet contribute nothing, so a frame in progress
   * never shows half-rendered tiles.
   */
  static BufferedImage compositeFrame(final Tile[] tiles, final int width, final int height) {
    final BufferedImage frame =
        new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics g = frame.getGraphics();
    try {
      if (RendererDelegator.scenic_background) {
        // Pan-aware, exactly like the tile miss samples, so the base
        // matches the tiles at every boundary and while a frame is
        // still rendering.
        final BufferedImage scenic =
            ScenicBackground.imageFor(width, height);
        final int horizon = height / 2;
        for (int y = 0; y < height; y++) {
          final boolean sky = y < horizon;
          for (int x = 0; x < width; x++) {
            frame.setRGB(x, y,
                ScenicBackground.sampleWithPan(scenic, x, y, sky));
          }
        }
      } else {
        g.setColor(RendererDelegator.color_background);
        g.fillRect(0, 0, width, height);
      }
      for (int i = 0; i < tiles.length; i++) {
        final ShownTile shown = tiles[i].shown;
        if (shown == null) {
          continue;
        }
        g.drawImage(shown.image, shown.rx0, shown.ry0, null);
      }
    } finally {
      g.dispose();
    }
    return frame;
  }

  /**
   * Builds the tile grid: divisor-sized blocks covering the canvas, the
   * same tiles the default renderer uses. Tiles cover every pixel with
   * no gaps (Tim, 2026-10-04: the old show-tiles margin left 4-pixel
   * gaps that markTilesDirty could not assign, cutting nodes off at
   * tile boundaries). The grid lines for "show tiles" are drawn as a
   * screen overlay, not as gaps.
   */
  static Tile[] buildTileGrid(final int width, final int height) {
    if (RendererTileManager.one_big_tile) {
      // Tim: one big tile instead of the grid. The tile covers the
      // canvas; the content rectangle crops to the model during render.
      return new Tile[] { new Tile(0, 0, width, height) };
    }
    final int divisor = RendererTileManager.divisor;
    final int nx = width / divisor + 1;
    final int ny = height / divisor + 1;
    final Tile[] tiles = new Tile[nx * ny];
    int i = 0;
    for (int ty = 0; ty < ny; ty++) {
      for (int tx = 0; tx < nx; tx++) {
        final int x0 = tx * divisor;
        final int y0 = ty * divisor;
        final int w = Math.min(divisor, width - x0);
        final int h = Math.min(divisor, height - y0);
        if (w > 0 && h > 0) {
          tiles[i++] = new Tile(x0, y0, w, h);
        }
      }
    }
    // An exact multiple of the divisor leaves a degenerate zero-area tile;
    // it covers no pixels, so it is dropped.
    final Tile[] result = new Tile[i];
    System.arraycopy(tiles, 0, result, 0, i);
    return result;
  }

  void buildTiles(final int width, final int height, final boolean show_tiles) {
    this.tiles = buildTileGrid(width, height);
    this.canvas_width = width;
    this.canvas_height = height;
    this.last_show_tiles = show_tiles;
    this.frame_done = true;
    this.tile_empty = null;
    this.staged_skip = null;
    final int divisor = RendererTileManager.divisor;
    if (RendererTileManager.one_big_tile) {
      this.tile_nx = 1;
    } else {
      this.tile_nx = (width + divisor - 1) / divisor;
    }
    this.frame_image = null;
    this.frame_staged = false;
  }

  /**
   * Starts a frame, re-tracing every tile except the ones marked skip.
   * A skipped tile was empty and is still empty: it keeps the snapshot
   * it published last frame (and its done flag, still true from the
   * frame that rendered it), so the "every tile done" check below only
   * waits on re-traced tiles. Each re-traced tile traces only its dirty
   * rectangle, unioned with the rectangle it showed last frame -- like
   * the polygon renderer's tile.union, this repaints pixels where
   * geometry used to be as well as where it is now. On a render-all
   * frame (global true, a degenerate walk with dirty null, or the
   * first frame) every tile traces its whole area instead. The last
   * tile to finish publishes the frame, mixing fresh and retained
   * snapshots, exactly like a full frame.
   */
  private void startFrame(final NodeManager manager, final boolean[] skip,
      RectangleInt[] dirty, final boolean global) {
    final long id = ++this.frame_id;
    this.frame_done = false;

    final RayCamera camera = new RayCamera();
    // Direct model walk: no intermediate scene copy.
    final Primitive[] primitives = RayScene.build(manager);
    final BVH bvh = new BVH(primitives);
    final RTRing[] rings = RayScene.selectionRings(manager,
        camera.getEyeX(), camera.getEyeY(), camera.getEyeZ());
    // Captured for this frame's workers: the next frame's walk must
    // not swap the grid under tiles still tracing. Passed even on
    // global frames -- shadows only darken pixels a ray hits, and the
    // scenic background is pre-filled before any block is skipped, so
    // a proved-blank block is background either way.
    final OccupancyGrid grid = RendererDelegator.raytracer_occupancy_grid
        ? this.occupancy_grid : null;

    final Tile[] tiles = this.tiles;
    // Clear every tile's done flag before submitting any task: a fast
    // task's "all done" scan must never observe a stale true for a tile
    // this loop has not reached yet, or it would publish the frame
    // prematurely and let the next repaint start a new frame while this
    // one's tasks are still queued (their id check would then drop them).
    // The staged rectangle is written here too, before the tasks that
    // read it are submitted.
    //
    // Whole tiles are traced when every pixel is suspect -- a global
    // effect, a degenerate walk -- and on the first frame, where an
    // empty dirty rectangle would otherwise stage a zero-area image.
    // (tile_empty is still the previous frame's here: it is updated
    // after startFrame returns.)
    final boolean force_whole =
        dirty == null || global || this.tile_empty == null;
    int submitted = 0;
    for (int i = 0; i < tiles.length; i++) {
      tiles[i].traced_this_frame = skip == null || !skip[i];
      if (skip == null || !skip[i]) {
        final Tile tile = tiles[i];
        final RectangleInt last = tile.last_dirty;
        if (force_whole) {
          tile.rx0 = tile.x0;
          tile.ry0 = tile.y0;
          tile.rx1 = tile.x0 + tile.width - 1;
          tile.ry1 = tile.y0 + tile.height - 1;
        } else {
          final RectangleInt rect = dirty[i];
          tile.rx0 = Math.min(rect.min_x, last.min_x);
          tile.ry0 = Math.min(rect.min_y, last.min_y);
          tile.rx1 = Math.max(rect.max_x, last.max_x);
          tile.ry1 = Math.max(rect.max_y, last.max_y);
        }
        // Remember what this frame's snapshot is authoritative for, so
        // the next frame's union repaints anything that was dirty here:
        // the whole tile when a global effect (or a degenerate walk)
        // made every pixel suspect, else the true dirty rectangle. A
        // first frame forced whole by nothing global converges back to
        // the tight rectangles on the very next frame.
        if (global || dirty == null) {
          last.min_x = tile.x0;
          last.min_y = tile.y0;
          last.max_x = tile.x0 + tile.width - 1;
          last.max_y = tile.y0 + tile.height - 1;
        } else {
          last.setTo(dirty[i]);
        }
        tile.done = false;
      }
    }
    for (int i = 0; i < tiles.length; i++) {
      if (skip != null && skip[i]) {
        continue;
      }
      final Tile tile = tiles[i];
      submitted++;
      POOL.execute(new Runnable() {
        public void run() {
          renderTile(id, tiles, tile, camera, bvh, rings, grid);
        }
      });
    }
    if (submitted == 0) {
      // Every tile was skipped: there is no task to complete the frame,
      // so it is complete immediately. Without this, frame_done would
      // stay false forever and no further frame would ever start.
      // Nothing was re-traced, so there is nothing to stage or blit.
      this.frame_done = true;
    }
  }

  private void renderTile(final long id, final Tile[] tiles, final Tile tile, final RayCamera camera,
      BVH bvh, final RTRing[] rings, final OccupancyGrid grid) {
    if (RendererDelegator.renderer != this) {
      // The user switched to another renderer mid-frame: drop the tile
      // instead of burning CPU on an image nobody will display. Best
      // effort (the field is not volatile); a stale read just means the
      // tile renders as it does today.
      return;
    }
    // The tile's staged rectangle: a sub-rectangle of the tile. Tracing
    // it renders exactly the pixels the corresponding region of a
    // whole-tile trace would: the anti-aliasing jitter is seeded from
    // absolute screen coordinates and pixellation blocks are
    // screen-aligned, so neither depends on the trace origin.
    final int rx0 = tile.rx0;
    final int ry0 = tile.ry0;
    final int rw = tile.rx1 - tile.rx0 + 1;
    final int rh = tile.ry1 - tile.ry0 + 1;
    final int[] pixels = new int[rw * rh];
    // Note: "Show rendering details" (show_active_tiles) draws a red
    // inner border per tile (Tim, 2026-10-05), not a fill.
    final Raytracer.HitStats stats = new Raytracer.HitStats();
    Raytracer.renderTile(rx0, ry0, rw, rh, camera, bvh, rings, pixels,
        stats, grid);
    if (id != this.frame_id) {
      // Superseded by a newer frame; drop the work.
      return;
    }
    final BufferedImage image = new BufferedImage(rw, rh,
        BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, rw, rh, pixels, 0, rw);
    tile.image = image;
    tile.stats = stats;
    tile.done = true;

    boolean all_done = true;
    for (int i = 0; i < tiles.length; i++) {
      if (!tiles[i].done) {
        all_done = false;
        break;
      }
    }
    if (!all_done) {
      // Not the last tile: store the work, but display nothing yet. The
      // frame is blitted all at once when every tile is done.
      return;
    }

    // Last tile of the frame: publish every tile's snapshot at once, so
    // repaints never show a half-rendered frame.
    publishFrame(tiles);
    this.frame_done = true;
    // The next repaint re-composites the offscreen frame and blits what
    // changed; the screen never shows the frame being assembled.
    this.frame_staged = true;

    // Ask the main loop for another pass so the finished frame displays,
    // even when the model is not animating.
    RendererDelegator.repaint_some_objects = true;
    if (RendererDelegator.canvas != null && RendererDelegator.canvas.getPanel() != null) {
      RendererDelegator.canvas.getPanel().repaint();
    }
  }

  /**
   * Publishes every tile's finished snapshot at once. Repaints only ever
   * draw the published snapshots, so the frame appears on screen whole --
   * never tile by tile. The caller must have observed every tile done;
   * each worker wrote its tile's image and stats before its (volatile)
   * done flag, so they are visible here.
   */
  static void publishFrame(final Tile[] tiles) {
    long primary_rays = 0;
    long primary_hits = 0;
    long secondary_rays = 0;
    for (int i = 0; i < tiles.length; i++) {
      final Tile t = tiles[i];
      final Raytracer.HitStats s = t.stats;
      final boolean active = s != null && s.hits > 0;
      // The hit statistics are relative to the staged rectangle's
      // origin; the content rectangle is translated to screen
      // coordinates here.
      t.shown = new ShownTile(t.image, t.rx0, t.ry0, active,
          active ? t.rx0 + s.min_x : 0, active ? t.ry0 + s.min_y : 0,
          active ? t.rx0 + s.max_x : 0, active ? t.ry0 + s.max_y : 0);
      // Ray counter: only tiles traced this frame contribute -- a
      // skipped tile's stats are last frame's, retained for the
      // overlay, and counting them again would inflate the readout.
      if (s != null && t.traced_this_frame) {
        primary_rays += s.primary_rays;
        primary_hits += s.primary_hits;
        secondary_rays += s.secondary_rays;
      }
    }
    // One completed frame, however many AWT paints it takes to display.
    RendererDelegator.countRayFrame(primary_rays, primary_hits,
        secondary_rays);
    RendererDelegator.countRenderedFrame();
  }

  /**
   * Each tile's dirty rectangle for the coming frame: the union of every
   * element's screen box clipped to the tile, empty when the tile holds
   * no geometry. The element walk mirrors RayScene.build's filters
   * exactly, so every pixel the frame can paint belongs to some
   * element's bounds, and a tile left marked empty is truly
   * background-only. Returns null when an element's projection is
   * degenerate (behind the camera); the caller then re-traces
   * everything.
   *
   * <p>The same walk marks the occupancy grid (Tim, 2026-12-13) with
   * the same boxes, so the coarse-to-fine renderer can skip blocks no
   * element touches. The grid holds only the current frame's boxes:
   * a skipped block keeps the tile's background pre-fill, which is
   * what erases geometry that was there last frame. When the setting
   * is off, or the walk returns null, the grid is null and tracing is
   * exactly as before.
   */
  RectangleInt[] computeDirtyRects(final NodeManager manager) {
    final Tile[] tiles = this.tiles;
    final int divisor = RendererTileManager.divisor;
    final int width = this.canvas_width;
    final int height = this.canvas_height;
    final int nx = this.tile_nx;
    final RectangleInt[] rects = new RectangleInt[tiles.length];
    for (int i = 0; i < rects.length; i++) {
      rects[i] = new RectangleInt(Integer.MAX_VALUE, Integer.MAX_VALUE,
          Integer.MIN_VALUE, Integer.MIN_VALUE);
    }
    // Null until the walk completes: a degenerate return below leaves
    // no grid, so workers fall back to the old perimeter probe.
    this.occupancy_grid = null;
    final OccupancyGrid grid = RendererDelegator.raytracer_occupancy_grid
        ? new OccupancyGrid(width, height) : null;

    if (World.render_nodes) {
      final List<?> nodes = manager.element;
      final int count = nodes.size();
      for (int i = 0; i < count; i++) {
        final Node node = (Node) nodes.get(i);
        final double radius = node.type.radius;
        if (radius <= 0.0) {
          continue;
        }
        final int z = node.pos.z;
        final int world_per_pixel =
            Coords.shift_constant_z + (z >> Coords.shift_z);
        if (world_per_pixel <= 0) {
          return null;
        }
        final long sx = Coords.getXCoords(node.pos.x, z);
        final long sy = Coords.getYCoords(node.pos.y, z);
        // The sphere's front hemisphere is closer to the camera, so it
        // projects larger than radius / wpp_at_center. Use the front
        // depth for the screen radius, or the tile culling will clip
        // the node's silhouette at tile edges. (Tim, 2026-10-04)
        final int z_front = z - (int) Math.ceil(radius);
        final int wpp_front =
            Coords.shift_constant_z + (z_front >> Coords.shift_z);
        final int wpp = wpp_front > 0 ? wpp_front : world_per_pixel;
        long r = (long) Math.ceil(radius / wpp) + 2;
        if (node.type.selected) {
          // The billboard selection ring reaches 4/3 the node radius
          // plus 8 pixels, exactly like RayScene.selectionRings.
          final long ring =
              (long) Math.ceil(radius * 4.0 / 3.0 / wpp) + 8 + 2;
          if (ring > r) {
            r = ring;
          }
        }
        markElementBox(rects, grid, tiles, nx, divisor, width, height,
            sx - r, sy - r, sx + r, sy + r);
      }
    }

    if (World.render_links) {
      final LinkManager link_manager = manager.getLinkManager();
      final List<?> links = link_manager.element;
      final int count = links.size();
      for (int i = 0; i < count; i++) {
        final Link link = (Link) links.get(i);
        if (link.type.hidden) {
          continue;
        }
        final double radius = link.type.radius;
        if (radius <= 0.0) {
          continue;
        }
        final Node[] ends = link.nodes;
        if (ends.length == 0) {
          continue;
        }
        // Mark the link span by span, the way the polygon renderer tiles
        // each segment by its own tight box: a single AABB over the whole
        // span marks length-squared tiles for a diagonal link instead of
        // length. (A one-node link renders nothing, so it marks nothing.)
        for (int s = 0; s + 1 < ends.length; s++) {
          if (markLinkSpanDirty(rects, grid, tiles, nx, divisor, width,
              height, ends[s], ends[s + 1], radius)) {
            return null;
          }
        }
      }
    }

    if (World.render_faces) {
      final FaceManager face_manager = manager.getFaceManager();
      final List<?> faces = face_manager.element;
      final int count = faces.size();
      for (int i = 0; i < count; i++) {
        final Face face = (Face) faces.get(i);
        final java.util.ArrayList<Node> nodes = face.nodes;
        final int points = nodes.size();
        if (points < 3) {
          continue;
        }
        long x0 = Long.MAX_VALUE;
        long y0 = Long.MAX_VALUE;
        long x1 = Long.MIN_VALUE;
        long y1 = Long.MIN_VALUE;
        for (int s = 0; s < points; s++) {
          final Node node = nodes.get(s);
          final int z = node.pos.z;
          final int world_per_pixel =
              Coords.shift_constant_z + (z >> Coords.shift_z);
          if (world_per_pixel <= 0) {
            return null;
          }
          final long sx = Coords.getXCoords(node.pos.x, z);
          final long sy = Coords.getYCoords(node.pos.y, z);
          if (sx - 2 < x0) {
            x0 = sx - 2;
          }
          if (sy - 2 < y0) {
            y0 = sy - 2;
          }
          if (sx + 2 > x1) {
            x1 = sx + 2;
          }
          if (sy + 2 > y1) {
            y1 = sy + 2;
          }
        }
        markElementBox(rects, grid, tiles, nx, divisor, width, height,
            x0, y0, x1, y1);
      }
    }

    this.occupancy_grid = grid;
    return rects;
  }

  /** The grid the last completed walk built, or null; for tests. */
  OccupancyGrid occupancyGrid() {
    return this.occupancy_grid;
  }

  /**
   * Whether a drag-box selection is currently active. The box is drawn
   * as a screen-space overlay after the blit (Tim, 2026-10-04), so it
   * never touches the tiles.
   */
  private static boolean isDragBoxActive() {
    return RendererDelegator.drag_box_start != null
        && RendererDelegator.drag_box_end != null;
  }

  /**
   * Draws the drag-box selection rectangle with the given Graphics. The
   * four 3px-thick edges are filled rectangles, matching
   * RendererDragBox.drawThickLine.
   */
  private static void drawDragBox(final Graphics g) {
    final java.awt.Point start = RendererDelegator.drag_box_start;
    final java.awt.Point end = RendererDelegator.drag_box_end;
    final int x0 = Coords.getPixelFromInternalCoords(
        Math.min(start.x, end.x));
    final int x1 = Coords.getPixelFromInternalCoords(
        Math.max(start.x, end.x));
    final int y0 = Coords.getPixelFromInternalCoords(
        Math.min(start.y, end.y));
    final int y1 = Coords.getPixelFromInternalCoords(
        Math.max(start.y, end.y));
    g.setColor(RendererDelegator.colour_selected);
    final int t = 3;
    // Left, top, bottom, right edges.
    g.fillRect(x0 - t, y0 - t, 2 * t, y1 - y0 + 2 * t);
    g.fillRect(x0 - t, y0 - t, x1 - x0 + 2 * t, 2 * t);
    g.fillRect(x0 - t, y1 - t, x1 - x0 + 2 * t, 2 * t);
    g.fillRect(x1 - t, y0 - t, 2 * t, y1 - y0 + 2 * t);
  }

  /**
   * Unions a link span's screen box into every tile's dirty rectangle.
   * The span is split into pieces of at most one tile, and each piece is
   * marked by its own tight box: the perspective projection of a straight
   * 3D span is a straight 2D segment, so linearly interpolating the
   * projected endpoints is exact for the centreline, and the pixel radius
   * only shrinks or grows smoothly with depth. Returns true when the span
   * sits on or behind the eye plane (a degenerate view: the caller
   * re-traces everything).
   *
   * <p>The occupancy grid gets the same span split far finer (pieces of
   * at most {@link #GRID_LINK_PIECE} pixels): a tile-sized piece's box
   * would mark the whole triangle beside a diagonal cable, defeating
   * the grid. The dirty-rectangle pieces are unchanged, so the union
   * result is bit-for-bit what it was before the grid.
   */
  private static boolean markLinkSpanDirty(final RectangleInt[] rects,
      final OccupancyGrid grid, final Tile[] tiles,
      int nx, final int divisor, final int width, final int height, final Node a, final Node b,
      double radius) {
    final int ax = a.pos.x;
    final int ay = a.pos.y;
    final int az = a.pos.z;
    final int bx = b.pos.x;
    final int by = b.pos.y;
    final int bz = b.pos.z;
    final long sax = Coords.getXCoords(ax, az);
    final long say = Coords.getYCoords(ay, az);
    final long sbx = Coords.getXCoords(bx, bz);
    final long sby = Coords.getYCoords(by, bz);
    final double dx = sbx - sax;
    final double dy = sby - say;
    int pieces = (int) Math.ceil(Math.sqrt(dx * dx + dy * dy) / divisor);
    if (pieces < 1) {
      pieces = 1;
    }
    for (int p = 0; p < pieces; p++) {
      final double t0 = (double) p / pieces;
      final double t1 = (double) (p + 1) / pieces;
      // Covers the cable cylinder and the strut's mid-span bulge,
      // both of which stay within the link radius of the span.
      final long[] c0 = projectLinkPoint(ax, ay, az, bx, by, bz, t0,
          radius);
      if (c0 == null) {
        return true;
      }
      final long[] c1 = projectLinkPoint(ax, ay, az, bx, by, bz, t1,
          radius);
      if (c1 == null) {
        return true;
      }
      final long r = Math.max(c0[2], c1[2]);
      markTilesDirty(rects, tiles, nx, divisor, width, height,
          Math.min(c0[0], c1[0]) - r, Math.min(c0[1], c1[1]) - r,
          Math.max(c0[0], c1[0]) + r, Math.max(c0[1], c1[1]) + r);
    }
    if (grid != null) {
      int grid_pieces =
          (int) Math.ceil(Math.sqrt(dx * dx + dy * dy) / GRID_LINK_PIECE);
      if (grid_pieces < 1) {
        grid_pieces = 1;
      }
      for (int p = 0; p < grid_pieces; p++) {
        final double t0 = (double) p / grid_pieces;
        final double t1 = (double) (p + 1) / grid_pieces;
        final long[] c0 = projectLinkPoint(ax, ay, az, bx, by, bz, t0,
            radius);
        if (c0 == null) {
          return true;
        }
        final long[] c1 = projectLinkPoint(ax, ay, az, bx, by, bz, t1,
            radius);
        if (c1 == null) {
          return true;
        }
        final long r = Math.max(c0[2], c1[2]);
        markGridBox(grid, Math.min(c0[0], c1[0]) - r,
            Math.min(c0[1], c1[1]) - r, Math.max(c0[0], c1[0]) + r,
            Math.max(c0[1], c1[1]) + r);
      }
    }
    return false;
  }

  /** Longest link-span piece marked into the occupancy grid, in pixels. */
  private static final int GRID_LINK_PIECE = 16;

  /**
   * Marks one element's screen box into both the tiles' dirty
   * rectangles and the occupancy grid, so the two never disagree about
   * where geometry can paint.
   */
  private static void markElementBox(final RectangleInt[] rects,
      final OccupancyGrid grid, final Tile[] tiles, final int nx,
      final int divisor, final int width, final int height,
      final long x0, final long y0, final long x1, final long y1) {
    markTilesDirty(rects, tiles, nx, divisor, width, height,
        x0, y0, x1, y1);
    if (grid != null) {
      markGridBox(grid, x0, y0, x1, y1);
    }
  }

  /**
   * Marks a screen box into the occupancy grid, grown by the
   * pixellation bleed exactly as markTilesDirty grows the dirty
   * rectangles: at px > 1 one ray paints a whole px-by-px block, so
   * painted pixels land up to px past the geometry's box.
   */
  private static void markGridBox(final OccupancyGrid grid,
      final long x0, final long y0, final long x1, final long y1) {
    final int px = RendererDelegator.pixellation;
    if (px > 1) {
      grid.markBox(x0 - px, y0 - px, x1 + px, y1 + px);
    } else {
      grid.markBox(x0, y0, x1, y1);
    }
  }

  /**
   * Projects the point a fraction t along the 3D span a-b to the screen,
   * with the link's pixel radius there. Returns {sx, sy, r}, or null
   * when the point sits on or behind the eye plane.
   */
  private static long[] projectLinkPoint(final int ax, final int ay, final int az, final int bx,
      int by, final int bz, final double t, final double radius) {
    final int x = (int) (ax + (bx - ax) * t);
    final int y = (int) (ay + (by - ay) * t);
    final int z = (int) (az + (bz - az) * t);
    final int world_per_pixel =
        Coords.shift_constant_z + (z >> Coords.shift_z);
    if (world_per_pixel <= 0) {
      return null;
    }
    // The int rounding moves the point under a world unit: far below the
    // +2 pixel padding folded into r.
    return new long[] {Coords.getXCoords(x, z), Coords.getYCoords(y, z),
        (long) Math.ceil(radius / world_per_pixel) + 2};
  }

  /**
   * Unions an element's screen rectangle into every tile's dirty
   * rectangle it touches, clipped to each tile's own bounds. Fully
   * off-screen elements touch no tile. With "show tiles" the tiles are
   * shrunk by a margin, so a box can cross a tile's tile without touching
   * the tile itself: the per-tile clip leaves such tiles' rectangles
   * empty.
   *
   * At px > 1 the rectangle grows by px on every side first. One ray
   * shades a whole px-by-px screen block, so painted pixels land up to
   * px - 1 past the integer content edge -- on +x/+y only with
   * anti-aliasing off (the representative ray goes through the block's
   * top-left), on all four sides with it on (its sub-pixel rays spread
   * over the whole block). The geometry walks pad by 2px, which covers
   * px <= 3; without this growth the 4x4/5x5 block fragments outside
   * the staged rectangle survive as trails (the same growth the
   * polygon renderer got in 91444c2). The drag-box damage comes
   * through here too: it is screen-space and already padded, so the
   * extra margin just re-traces a few more pixels while dragging.
   */
  static void markTilesDirty(final RectangleInt[] rects, final Tile[] tiles, final int nx,
      int divisor, final int width, final int height,
      long x0, long y0, long x1, long y1) {
    final int px = RendererDelegator.pixellation;
    long dirty_x0 = x0;
    long dirty_y0 = y0;
    long dirty_x1 = x1;
    long dirty_y1 = y1;
    if (px > 1) {
      dirty_x0 -= px;
      dirty_y0 -= px;
      dirty_x1 += px;
      dirty_y1 += px;
    }
    if (RendererTileManager.one_big_tile) {
      // Tim: one big tile -- there's only tile 0, mark it dirty.
      // Clamp to the canvas.
      if (dirty_x1 < 0 || dirty_y1 < 0 || dirty_x0 >= width || dirty_y0 >= height) {
        return;
      }
      if (dirty_x0 < 0) {
        dirty_x0 = 0;
      }
      if (dirty_y0 < 0) {
        dirty_y0 = 0;
      }
      if (dirty_x1 >= width) {
        dirty_x1 = width - 1;
      }
      if (dirty_y1 >= height) {
        dirty_y1 = height - 1;
      }
      rects[0].unionBox(dirty_x0, dirty_y0, dirty_x1, dirty_y1);
      return;
    }
    if (dirty_x1 < 0 || dirty_y1 < 0 || dirty_x0 >= width || dirty_y0 >= height) {
      return;
    }
    if (dirty_x0 < 0) {
      dirty_x0 = 0;
    }
    if (dirty_y0 < 0) {
      dirty_y0 = 0;
    }
    if (dirty_x1 >= width) {
      dirty_x1 = width - 1;
    }
    if (dirty_y1 >= height) {
      dirty_y1 = height - 1;
    }
    // Clamped to the canvas, every (tx, ty) in range names a real tile:
    // only the trailing column/row past the canvas edge was dropped from
    // the grid, and index = ty * tile_nx + tx packs rows tightly.
    // Uses the shared tile-index logic (Tim, 2026-10-03) so the ray tracer
    // agrees with the polygon renderer on tile boundaries.
    final int tx0 = com.springie.render.modules.modern.RendererTileManager
        .tileForPixel((int) dirty_x0, divisor);
    final int tx1 = com.springie.render.modules.modern.RendererTileManager
        .tileForMaxPixel((int) dirty_x1, divisor);
    final int ty0 = com.springie.render.modules.modern.RendererTileManager
        .tileForPixel((int) dirty_y0, divisor);
    final int ty1 = com.springie.render.modules.modern.RendererTileManager
        .tileForMaxPixel((int) dirty_y1, divisor);
    for (int ty = ty0; ty <= ty1; ty++) {
      final int row = ty * nx;
      for (int tx = tx0; tx <= tx1; tx++) {
        final Tile tile = tiles[row + tx];
        final long cx0 = Math.max(dirty_x0, tile.x0);
        final long cy0 = Math.max(dirty_y0, tile.y0);
        final long cx1 =
            Math.min(dirty_x1, (long) tile.x0 + tile.width - 1);
        final long cy1 =
            Math.min(dirty_y1, (long) tile.y0 + tile.height - 1);
        if (cx0 > cx1 || cy0 > cy1) {
          continue;
        }
        rects[row + tx].unionBox(cx0, cy0, cx1, cy1);
      }
    }
  }
}
