package com.springie.render;
import com.springie.composite.Reproduction;
import com.springie.context.ContextManager;
import com.springie.explosions.fragments.LineFragmentManager;
import com.springie.explosions.particles.ParticleManager;
import com.springie.geometry.Coords;
import com.springie.metrics.DampingOptimizer;
import com.springie.metrics.WobbleMeter;
import com.springie.render.modules.ModularRendererBase;
import com.springie.render.modules.modern.ModularRendererNew;
import com.springie.render.modules.raytraced.ModularRendererRaytraced;
import com.springie.utilities.random.JUR;
import com.springie.world.World;
import com.springie.world.WorldManager;
import java.awt.Color;
import java.awt.Graphics;

/*
 * To do: ======
 * 
 * Add a "low number of bits" live/dead array - to postpone cache thrashing...?
 * 
 */

public final class RendererDelegator {
  private RendererDelegator() {
    // ...
  }

  public static ModularRendererBase renderer = new ModularRendererNew();

  /** The GUI selection drag-box painter (was RendererArrays.renderer_drag_box). */
  public static final RendererDragBox drag_box = new RendererDragBox();

  public static int virgin_paint;

  static int direction = 1;

  public static int generation;

  public static boolean repaint_all_objects = true;
  public static boolean show_boundary_box = true;
  public static boolean show_exhaust;
  public static boolean render_anaglyph;
  /** The main canvas; set by FrEnd during initialization. */
  public static RenderCanvas canvas;
  /** Drag-box selection points; set by the GUI's DragBoxManager. */
  public static java.awt.Point drag_box_start;
  public static java.awt.Point drag_box_end;

  public static boolean repaint_some_objects = true;

  public static Graphics graphics_handle;

  static JUR rnd = new JUR();

  public static int color_background_number = 0xFF000000;

  public static Color color_background = new Color(color_background_number);

  /**
   * When true, the background is the procedural grass/sky texture
   * (ScenicBackground) instead of the flat background colour, in both
   * the default and the ray-traced renderer.
   */
  public static boolean scenic_background = false;

  public static int colour_selected_number = 0xFFFF0000;

  public static Color colour_selected = new Color(colour_selected_number);

  public static int color_charge_number = 0xFF0000C0;

  /**
   * Number of sides of the open tube that struts and cables render as
   * (2, 3, 4, 6 or 8). 2 is a cylindrical billboard that always faces
   * the viewer; 3 is the fastest true tube, 8 the smoothest. The tube
   * ends are left open: capping them costs polygons without helping
   * the picture.
   */
  public static int link_sides = 4;

  /**
   * Ray-traced glossiness as a percentage (10-100): each lit surface
   * gets a broad, smooth specular sheen whose strength follows the
   * setting -- 50% means every pixel receives half-strength glossy
   * light, never a per-pixel coin flip. The glossiness_enabled
   * checkbox is the off switch; the dropdown only shows while it is
   * on. Defaults to off.
   */
  public static boolean glossiness_enabled = false;

  public static int glossiness = 50;

  /**
   * Ray-traced shadows. Each surface point casts a ray at the light; when
   * something blocks it, the point gets ambient light only.
   */
  public static boolean shadows = false;

  /**
   * Soft shadows for the ray tracer (Tim, 2026-10-03): when on (and shadows
   * are on), each light casts multiple jittered shadow rays, giving
   * penumbras instead of hard edges. Costs ~4x the shadow rays.
   */
  public static boolean soft_shadows = false;

  /**
   * Single-bounce reflections on nodes (Tim, 2026-10-03): shiny nodes
   * reflect the scene. Quality mode only.
   */
  public static boolean reflections_enabled = false;

  /**
   * Ambient occlusion (Tim, 2026-10-03): short hemisphere rays darken
   * crevices and contact areas. Quality mode only.
   */
  public static boolean ambient_occlusion = false;

  /**
   * Simple lighting for the ray tracer (Tim, 2026-10-03): the model is
   * illuminated from the front (as if the light is at the viewer). Nodes
   * are flat (base colour with depth fog); links and faces are shaded
   * by the angle between the surface normal and the view direction. No
   * light source model, no shadows, no specular/gloss/Fresnel/fill. A
   * stepping stone to a faster, lower-quality ray tracer.
   */
  public static boolean simple_lighting = false;

  /**
   * All lights in the ray tracer (Tim, 2026-12-11): when on (default),
   * the ray tracer shades from every light in LightSource.lights; when
   * off, it uses only the first four, the old hard-coded behaviour.
   * The "All lights in ray tracer" checkbox is the off switch.
   */
  public static boolean raytracer_all_lights = true;

  /**
   * Occupancy grid in the ray tracer (Tim, 2026-12-13): when on
   * (default), the coarse-to-fine renderer consults a screen-space
   * grid of the elements' screen boxes and fires no rays into blocks
   * no element can touch, instead of probing the whole perimeter of
   * every all-miss block for thin cables. When off, the old perimeter
   * probe runs exactly as before. The "Occupancy grid" checkbox is
   * the off switch.
   */
  public static boolean raytracer_occupancy_grid = true;

  /**
   * When true (default), the fast ray tracer uses the coarse-to-fine fill
   * algorithm (4x4 blocks, 4 corner rays; fill if uniform, else full trace).
   * (Tim, 2026-10-03)
   */
  public static int coarse_to_fine = 32;

  /**
   * Ray-traced specular highlights as a percentage (10-100): the
   * Blinn-Phong sparkle where a surface reflects the light straight at
   * the viewer. The specular_enabled checkbox is the off switch; the
   * dropdown only shows while it is on. Defaults to on at 100%.
   */
  public static boolean specular_enabled = true;

  public static int specular = 100;

  /**
   * Fresnel rim light as a percentage (10-100). Surfaces gain a
   * view-dependent rim that follows Schlick's approximation: nothing
   * head-on, rising to the full percentage of white light at
   * silhouette (grazing) angles -- the look of real reflective
   * surfaces, which mirror more at a glancing view. The
   * fresnel_enabled checkbox is the off switch; the dropdown only
   * shows while it is on. Like the specular highlight it needs direct
   * light, so shadowed points get none. Defaults to off.
   */
  public static boolean fresnel_enabled = false;

  public static int fresnel = 50;

  /**
   * Light intensities and colors (Tim, 2026-10-04): now stored per-light
   * in LightSource.lights (N lights). The old red_light_pct etc. fields
   * are removed; use LightSource.lights instead.
   */

  /**
   * Ambient light (Tim, 2026-10-03): base illumination, 0-100%.
   * Default 0% (Tim, 2026-10-08).
   */
  public static int ambient_light_pct = 0;
  /** Stored ambient for colored-lighting mode (Tim, 2026-10-14). */
  public static int ambient_colored_pct = 0;
  /** Stored ambient for white-only mode (Tim, 2026-10-14). Default 80. */
  public static int ambient_white_pct = 80;

  /**
   * Anti-aliasing supersampling factor (1 to 5): 1x1 is off, 2x2, 3x3,
   * 4x4 and 5x5 render that many sub-samples per pixel and average them
   * with a box filter. Affects the modern tiled renderer (tiles are
   * rendered at n-times resolution and downsampled on blit) and the
   * ray-traced renderer (n-by-n sub-pixel rays per pixel). 1 is the
   * default.
   */
  public static int antialiasing = 1;

  /**
   * Pixellation factor (1 to 5): 1x1 is off, 2x2, 3x3, 4x4 and 5x5 render
   * one colour per n-by-n screen block and replicate it across the block,
   * producing a blocky, pixellated display -- the opposite of
   * anti-aliasing. Affects the modern tiled renderer (tiles are rendered
   * at 1/n resolution and nearest-neighbour upsampled on blit) and the
   * ray-traced renderer (one ray per n-by-n block). 1 is the default.
   *
   * <p>It is also the granularity setting for the speckle option
   * (see speckle): there it is the divisor for the traced fraction,
   * plus one, instead of a block size, so 1x1 means 1 pixel in 2 and
   * 2x2 means 1 pixel in 3.
   */
  public static int pixellation = 1;

  /** Speckle off: trace every pixel (Tim, 2026-12-11). */
  public static final int SPECKLE_SOLID = 0;

  /** Speckle on: trace 1 pixel in (pixellation + 1). */
  public static final int SPECKLE_SPARSE = 1;

  /** Speckle on, half as dense again: 1 pixel in 2 * (pixellation + 1). */
  public static final int SPECKLE_VERY_SPARSE = 2;

  /**
   * Speckle (Tim, 2026-12-11): the "Speckle" drop-down on the
   * ray-traced renderers (quality and fast). Solid traces every pixel,
   * as the quality renderer always did. Sparse traces only a fraction
   * of the pixels and leaves the rest as background, so the picture
   * is faster but fainter -- a speckle of lit dots instead of a solid
   * image. Very Sparse traces half as many again. Which pixels are
   * traced is random, re-chosen every frame, so the speckle shimmers
   * as the model animates. The fraction comes from the pixellation
   * (granularity) setting: Sparse traces each pixel with probability
   * 1 / (pixellation + 1), so 1x1 traces 1 in 2, 2x2 traces 1 in 3,
   * 3x3 traces 1 in 4, and so on; Very Sparse halves that.
   */
  public static int speckle = SPECKLE_SOLID;

  static long time_last_ms;

  static int frame_count;

  // Last computed readout, waiting for the next paint to publish it.
  static String fps_string;

  static boolean fps_dirty;

  // Ray counter (Tim, 2026-12-13): ray totals accumulated over the
  // same window as the FPS readout, from ray-traced frames only
  // (countRayFrame, called by the ray-traced renderer at publish).
  // Polygon/original frames contribute no rays, so a window with no
  // ray-traced frame publishes a placeholder, not a stale number.
  static long ray_primary_total;

  static long ray_hits_total;

  static long ray_secondary_total;

  static int ray_frame_count;

  static String rays_string;

  static boolean rays_dirty;

  public static void repaintAll() {
    if (renderer instanceof ModularRendererNew
        || renderer instanceof ModularRendererRaytraced) {
      repaint_some_objects = true;
    } else {
      repaint_all_objects = true;
    }
  }


  //static void resetGrid() {
    //RendererDelegator.repaint_all_objects = true;
  //}

  private static void incrementGenerationCount() {
    if (!World.paused) {
      RendererDelegator.generation += RendererDelegator.direction;
      World.generation += RendererDelegator.direction;
    }
  }

  public static void setColour(final int colour) {
    RendererDelegator.graphics_handle.setColor(new Color(colour));
    if (World.xor) {
      RendererDelegator.graphics_handle.setXORMode(color_background);
    }
  }

  public static void redrawChanged(final Graphics graphics) {
    RendererDelegator.graphics_handle = graphics;

    possibleInitialClear(graphics);

    // Tim: gold dots get their own simple 2D space, drawn BEFORE the
    // main model tiles. The tiles obliterate any dots underneath them.
    // Same renderer for ray-tracer and polygon mode.
    WorldMarkers.onFrame(World.centering_offset);
    WorldMarkers.drawUnder(graphics);

    // Mutually exclusive with message execution (see NewMessageManager):
    // the AWT-thread renderer must not access the model while the
    // animation thread is building it.
    synchronized (ContextManager.class) {
      RendererDelegator.passOnToUpdateMethods(graphics);
    }

    // Screen-space overlay, after the renderers' blits: shade the canvas
    // area outside the viewpoint box. This must run on every paint, not
    // just after a full clear -- the ray-traced renderer blits its whole
    // composite frame on each completed frame, which would erase a shade
    // painted only on clears. It is a no-op when the box covers the
    // canvas, and only a few fillRects otherwise, so animating the model
    // costs nothing extra. (Same reason BoundaryBoxDots repaints every
    // paint.)
    ViewportShade.shadeOutsideBox(graphics);

    renderDragBox(graphics);

    paintLoadError(graphics);

    refreshFpsLabel();

    if (components_updater != null) {
      components_updater.run();
    }
  }

  /**
   * Paints the last model-load error on the canvas (if any), instead
   * of leaving the user with a silent failure and a stack trace in
   * the logs.
   */
  private static void paintLoadError(final Graphics graphics) {
    final String error = World.load_error;
    if (error == null) {
      return;
    }
    graphics.setColor(java.awt.Color.RED);
    graphics.drawString(error, 20, 40);
  }

  /**
   * Records one fully rendered frame for the Statistics tab's
   * frames-per-second readout. Each renderer calls this exactly once
   * per completed frame -- never once per AWT paint, which in
   * ray-traced mode fires far more often than the asynchronous
   * renderer completes frames.
   *
   * <p>The readout refreshes every 50 frames, or every 2 seconds when
   * frames are slow (a ray-traced frame can take seconds), whichever
   * comes first. The label itself is updated on the paint path, so
   * this stays headless-safe for unit tests.
   */
  public static synchronized void countRenderedFrame() {
    final long now = System.currentTimeMillis();
    if (frame_count == 0) {
      // Start the window at the first frame, not at class load.
      time_last_ms = now;
    }
    frame_count++;
    final long duration = now - time_last_ms;
    if (frame_count >= 50 || duration >= 2000) {
      final double fps = frame_count / (duration / 1000.0D);
      time_last_ms = now;
      frame_count = 0;
      fps_string = "" + Math.round(fps);
      fps_dirty = true;
      rays_string = formatRays();
      rays_dirty = true;
      ray_primary_total = 0;
      ray_hits_total = 0;
      ray_secondary_total = 0;
      ray_frame_count = 0;
    }
  }

  /**
   * Records one ray-traced frame's ray totals for the "Rays per
   * frame" readout (Tim, 2026-12-13): primary rays, how many of
   * them hit geometry, and secondary (shadow/AO/reflection) rays.
   * Called by the ray-traced renderer at publish, on a tile worker
   * thread, alongside countRenderedFrame(); the totals accumulate
   * over the FPS window and the average is published on the paint
   * path, exactly like the FPS readout.
   */
  public static synchronized void countRayFrame(final long primary_rays,
      final long primary_hits, final long secondary_rays) {
    ray_primary_total += primary_rays;
    ray_hits_total += primary_hits;
    ray_secondary_total += secondary_rays;
    ray_frame_count++;
  }

  /**
   * The window's rays-per-frame readout: average primary rays per
   * ray-traced frame with the miss percentage -- the number that
   * shows how much tracing is wasted on blank space -- plus
   * secondary rays per frame when there are any. An em dash when
   * the window held no ray-traced frame.
   */
  private static String formatRays() {
    if (ray_frame_count == 0) {
      return "\u2014";
    }
    final long primary = Math.round(
        (double) ray_primary_total / ray_frame_count);
    final long miss_pct = ray_primary_total == 0 ? 0
        : Math.round(100.0D * (ray_primary_total - ray_hits_total)
            / ray_primary_total);
    String result = String.format(java.util.Locale.UK,
        "%,d (%d%% miss)", primary, miss_pct);
    final long secondary = Math.round(
        (double) ray_secondary_total / ray_frame_count);
    if (secondary > 0) {
      result += String.format(java.util.Locale.UK,
          " + %,d secondary", secondary);
    }
    return result;
  }

  /**
   * Publishes a freshly computed readout to the Display preferences. Called
   * from the paint path, so the AWT label is always touched on a thread
   * that may touch AWT.
   */
  /** Set by the GUI to display the FPS. */
  public static java.util.function.Consumer<String> fps_display;

  /** Set by the GUI to display the rays-per-frame readout. */
  public static java.util.function.Consumer<String> rays_display;

  static void refreshFpsLabel() {
    if (fps_dirty) {
      fps_dirty = false;
      if (fps_display != null) {
        fps_display.accept(fps_string);
      }
    }
    if (rays_dirty) {
      rays_dirty = false;
      if (rays_display != null) {
        rays_display.accept(rays_string);
      }
    }
  }

  /** Set by the GUI; called when the extension needs updating. */
  public static Runnable extension_updater;
  /** Set by the GUI; called to update enabled components. */
  public static Runnable components_updater;
  /** When to render labels (renderer setting). */
  public static int render_label_when = 2;
  /** Length of the shortest link (for scaling). */
  public static int length_of_shortest_link;

  private static void possibleInitialClear(final Graphics graphics) {
    if (World.module) {
      if (extension_updater != null) {
        extension_updater.run();
      }
    }

    if (RendererDelegator.repaint_all_objects || World.repaint_requested) {
      if (RendererDelegator.virgin_paint > 0) {
        RendererDelegator.virgin_paint--;
      } else {
        // first ensure there is no clip rectangle!
        graphics.setClip(0, 0, 19999, 19999);
        // then clear the big rectangle
        if (RendererDelegator.scenic_background && Coords.x_pixels > 0
            && Coords.y_pixels > 0) {
          graphics.drawImage(ScenicBackground.imageFor(Coords.x_pixels,
              Coords.y_pixels), 0, 0, null);
        } else {
          graphics.setColor(color_background);
          graphics.fillRect(0, 0, 19999, 19999);
        }
        renderer.reset();
        RendererDelegator.repaint_all_objects = false;
        World.repaint_requested = false;
      }
    }

    if (RendererDelegator.repaint_all_objects) {
      ContextManager.getNodeManager().renderer.clear();
      ContextManager.getNodeManager().renderer2.clear();
    }
  }

  /**
   * Olympics follow-cam markers, one path per renderer like the drag
   * box: the modern tiled renderer takes them as tile geometry (see
   * ModularRendererNew), the ray tracer joins their damage to its
   * dirty rectangles and plots them over the blit here. Only the old
   * polygon renderer paints straight onto the screen with no damage
   * repair, so only it gets the screen-space draw -- with a full
   * clear-and-redraw every frame while markers are up, or the old dots
   * would never be erased.
   */

  private static void renderDragBox(final Graphics graphics) {
    final boolean repaint = RendererDelegator.drag_box_end != null;

    // The modern tiled renderer draws the box into the tiles as geometry
    // (see ModularRendererNew.addDragBoxToTiles), and the ray tracer
    // draws it into the frame composite -- neither needs the
    // screen-space overlay. The old polygon renderer still uses it.
    final boolean modern_tiled = RendererDelegator.renderer
        instanceof com.springie.render.modules.modern.ModularRendererNew;
    final boolean raytraced = RendererDelegator.renderer
        instanceof com.springie.render.modules.raytraced.ModularRendererRaytraced;
    if (!modern_tiled && !raytraced) {
      // While a drag box is active every frame is fully repainted, which
      // covers the previous rectangle. (The drag box itself is only ever
      // drawn -- never erased -- so there is nothing to repair.) The ray
      // tracer includes the damaged region in its dirty rectangles; the
      // old polygon renderer gets a full clear-and-redraw (see below).
      final RendererDragBox drag_box_renderer = RendererDelegator.drag_box;
      drag_box_renderer.draw(graphics);
    }

    if (repaint) {
      // The ray-traced renderer blits a whole frame per paint; asking for
      // another repaint here turns every drag into a tight repaint loop,
      // and each blit erases the box before it is redrawn -- the box
      // flickers. The ray tracer already repaints on mouse moves (via
      // DragBoxManager.drag) and when frames complete, which is enough
      // to keep the box up to date.
      if (!raytraced) {
        RendererDelegator.canvas.getPanel().repaint();
        if (RendererDelegator.renderer
            instanceof com.springie.render.modules.original.ModularRendererOld) {
          // The old polygon renderer paints straight onto the screen with
          // no damage repair, so a draw-only drag rectangle would never be
          // erased: a click leaves a small red box behind, and a real drag
          // trails. Every frame while the box is up must be a full
          // clear-and-redraw instead.
          repaint_all_objects = true;
        } else {
          repaint_some_objects = true;
        }
      }
    }
  }

  static void passOnToUpdateMethods(final Graphics graphics) {
    // A slow renderer (the ray-traced one) holds the model while its
    // frame renders, so every model state is rendered exactly once, in
    // order, and the animation runs at render speed rather than skipping
    // states to stay real-time.
    final boolean hold = renderer.holdModelForFrame();

    if (!hold) {
      RendererDelegator.incrementGenerationCount();

      if (!World.paused) {
        ParticleManager.update();
        LineFragmentManager.update();
        Reproduction.handleReproduction(ContextManager.getNodeManager().creature_manager);
      }

      ContextManager.getNodeManager().nodeAndLinkUpdate();

      WobbleMeter.sampleIfActive(ContextManager.getLinkManager());

      DampingOptimizer.tickIfRunning(ContextManager.getLinkManager());

      stepIfNeeded();
    }

    // While the renderer holds the model for an in-flight frame, its
    // repaint() has nothing new to show until the frame stages -- so skip
    // the call instead of redrawing at the animation tick rate. A staged
    // frame always releases the hold first (the worker sets frame_done
    // before frame_staged), so the finished frame is never skipped here.
    // (Tim, 2026-10-17): no separate animation thread. World.headless
    // means "renderer off" -- physics runs via the normal AWT path
    // (above), but the pixel rendering is skipped entirely. Skip frames
    // renders 1 in N frames in normal (non-headless) mode.
    final boolean skip_frame = World.headless
        || World.headless_render_every > 1
            && generation % World.headless_render_every != 0;
    if ((!hold || renderer.hasStagedFrame()) && !skip_frame) {
      renderer.repaint(graphics, ContextManager.getNodeManager());
    }

    if (!hold) {
      WorldManager.privateWorldUnbufferedUpdate();
    }
  }

  public static void colourZero() {
    RendererDelegator.setColour(color_background_number);
  }

  public static void resize(final int x_pixels, final int y_pixels) {
    renderer.resize(x_pixels, y_pixels);
  }

  /**
   * Decrement the stepping counter synchronously with a physics frame.
   * This used to live in FrEnd.run(), but repaint() is async -- the
   * animation thread would decrement the counter and set paused=true
   * before the AWT thread ran the physics, losing steps. (Tim, 2026-09-30:
   * pause+step only advanced less than half the time.) By decrementing
   * here, right after nodeAndLinkUpdate(), each step corresponds to exactly
   * one physics frame. Package-private for testing.
   */
  static void stepIfNeeded() {
    if (World.stepping > 0) {
      if (--World.stepping == 0) {
        World.paused = true;
        if (World.stepping_finished != null) {
          World.stepping_finished.run();
        }
      }
    }
  }
}
