// This code has been placed into the public domain by its author

package com.springie.render;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The "Rays per frame" readout (Tim, 2026-12-13) accumulates ray
 * totals from ray-traced frames over the same window as the FPS
 * readout and publishes the per-frame average with the miss
 * percentage when the window closes. A window with no ray-traced
 * frame (polygon/original renderer) publishes an em dash, never a
 * stale number. Headless-safe like the FPS test: counting never
 * touches AWT.
 */
public class RendererDelegatorRaysTest {
  private int saved_frame_count;

  private long saved_time_last_ms;

  private String saved_fps_string;

  private boolean saved_fps_dirty;

  private long saved_ray_primary_total;

  private long saved_ray_hits_total;

  private long saved_ray_secondary_total;

  private int saved_ray_frame_count;

  private String saved_rays_string;

  private boolean saved_rays_dirty;

  @BeforeEach
  public void setUp() {
    this.saved_frame_count = RendererDelegator.frame_count;
    this.saved_time_last_ms = RendererDelegator.time_last_ms;
    this.saved_fps_string = RendererDelegator.fps_string;
    this.saved_fps_dirty = RendererDelegator.fps_dirty;
    this.saved_ray_primary_total = RendererDelegator.ray_primary_total;
    this.saved_ray_hits_total = RendererDelegator.ray_hits_total;
    this.saved_ray_secondary_total =
        RendererDelegator.ray_secondary_total;
    this.saved_ray_frame_count = RendererDelegator.ray_frame_count;
    this.saved_rays_string = RendererDelegator.rays_string;
    this.saved_rays_dirty = RendererDelegator.rays_dirty;
    RendererDelegator.frame_count = 0;
    RendererDelegator.fps_dirty = false;
    RendererDelegator.ray_primary_total = 0;
    RendererDelegator.ray_hits_total = 0;
    RendererDelegator.ray_secondary_total = 0;
    RendererDelegator.ray_frame_count = 0;
    RendererDelegator.rays_dirty = false;
  }

  @AfterEach
  public void tearDown() {
    RendererDelegator.frame_count = this.saved_frame_count;
    RendererDelegator.time_last_ms = this.saved_time_last_ms;
    RendererDelegator.fps_string = this.saved_fps_string;
    RendererDelegator.fps_dirty = this.saved_fps_dirty;
    RendererDelegator.ray_primary_total = this.saved_ray_primary_total;
    RendererDelegator.ray_hits_total = this.saved_ray_hits_total;
    RendererDelegator.ray_secondary_total =
        this.saved_ray_secondary_total;
    RendererDelegator.ray_frame_count = this.saved_ray_frame_count;
    RendererDelegator.rays_string = this.saved_rays_string;
    RendererDelegator.rays_dirty = this.saved_rays_dirty;
  }

  /** Closes the current window via the 50-frame rule. */
  private void closeWindow() {
    // Keep the window's duration non-zero so the fps is finite.
    RendererDelegator.countRenderedFrame();
    RendererDelegator.time_last_ms -= 100;
    for (int i = 1; i < 50; i++) {
      RendererDelegator.countRenderedFrame();
    }
    assertEquals(0, RendererDelegator.frame_count,
        "the window must have closed");
    assertTrue(RendererDelegator.rays_dirty,
        "closing the window must publish a rays readout");
  }

  @Test
  public void rayFramesAverageOverTheWindow() {
    // Two ray-traced frames: 100,000 primary rays each, 25% hits,
    // no secondaries. The other 48 frames are polygon frames and
    // must not dilute the average.
    RendererDelegator.countRayFrame(100000, 25000, 0);
    RendererDelegator.countRayFrame(100000, 25000, 0);
    closeWindow();
    assertEquals("100,000 (75% miss)", RendererDelegator.rays_string);
    assertEquals(0, RendererDelegator.ray_frame_count,
        "totals reset for the next window");
    assertEquals(0, RendererDelegator.ray_primary_total);
  }

  @Test
  public void secondaryRaysAreAppendedWhenPresent() {
    RendererDelegator.countRayFrame(10000, 9000, 4321);
    closeWindow();
    assertEquals("10,000 (10% miss) + 4,321 secondary",
        RendererDelegator.rays_string);
  }

  @Test
  public void noRayFramesPublishesPlaceholder() {
    // A stale readout from an earlier ray-traced window must not
    // survive a window of polygon frames.
    RendererDelegator.rays_string = "100,000 (75% miss)";
    closeWindow();
    assertEquals("\u2014", RendererDelegator.rays_string);
  }

  @Test
  public void nothingPublishesBeforeTheWindowCloses() {
    RendererDelegator.countRayFrame(1000, 500, 0);
    RendererDelegator.countRenderedFrame();
    assertFalse(RendererDelegator.rays_dirty);
    assertEquals(1, RendererDelegator.ray_frame_count);
  }
}
