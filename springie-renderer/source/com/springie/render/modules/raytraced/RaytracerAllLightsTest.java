// This code has been placed into the public domain by its author

package com.springie.render.modules.raytraced;

import com.springie.context.ContextManager;
import com.springie.elements.DeepObjectColourCalculator;
import com.springie.elements.nodes.NodeManager;
import com.springie.geometry.Coords;
import com.springie.render.RendererDelegator;
import com.springie.render.modules.modern.Light;
import com.springie.render.modules.modern.LightSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ray tracer shades from every light in LightSource.lights when the
 * "All lights in ray tracer" setting is on, and from only the first
 * four when it is off (Tim, 2026-12-11).
 *
 * <p>The pinned rig has four lights (red, green, blue, white). Two
 * extra lights are added on top: a blue light parked on the white
 * light's position and a magenta light parked on the green light's
 * position, so each extra light must change the picture when the
 * setting is on, and change nothing when it is off.
 */
public class RaytracerAllLightsTest {
  private final RaytracerTestState state = new RaytracerTestState();

  private static final int SIZE = 200;

  private int saved_x_pixels;

  private int saved_y_pixels;

  private int saved_x_pixelso2;

  private int saved_y_pixelso2;

  private int saved_shift_constant_x;

  private int saved_shift_constant_y;

  private int saved_shift_constant_z;

  private NodeManager saved_manager;

  private boolean saved_depth_is_relative;

  private boolean saved_all_lights;

  private boolean saved_simple_lighting;

  private int saved_antialiasing;

  private int saved_pixellation;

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

    this.saved_all_lights = RendererDelegator.raytracer_all_lights;
    this.saved_simple_lighting = RendererDelegator.simple_lighting;
    this.saved_antialiasing = RendererDelegator.antialiasing;
    this.saved_pixellation = RendererDelegator.pixellation;
    RendererDelegator.antialiasing = 1;
    RendererDelegator.pixellation = 1;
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
    RendererDelegator.raytracer_all_lights = this.saved_all_lights;
    RendererDelegator.simple_lighting = this.saved_simple_lighting;
    RendererDelegator.antialiasing = this.saved_antialiasing;
    RendererDelegator.pixellation = this.saved_pixellation;
    this.state.restore();
  }

  private BVH mixedScene() {
    final double s = 1 << Coords.shift;
    final Primitive[] primitives = new Primitive[] {
        new RTSphere(140 * s, 100 * s, 0.0, 60.0 * 192, 0xD0D0D0),
        new RTEllipsoid(60 * s, 150 * s, 0.0, 140 * s, 60 * s, 0.0,
            8.0 * 192, 0xC04040),
        new RTCylinder(40 * s, 40 * s, 0.0, 160 * s, 40 * s, 0.0,
            4.0 * 192, 0x40C040),
        new RTTriangle(60 * s, 120 * s, 0.0, 120 * s, 180 * s, 0.0,
            180 * s, 120 * s, 0.0, 0x4040C0), };
    return new BVH(primitives);
  }

  private int[] render(final BVH bvh) {
    final int[] pixels = new int[SIZE * SIZE];
    Raytracer.renderTile(0, 0, SIZE, SIZE, new RayCamera(), bvh, pixels);
    return pixels;
  }

  private static int countDifferent(final int[] a, final int[] b) {
    int differing = 0;
    for (int i = 0; i < a.length; i++) {
      if (a[i] != b[i]) {
        differing++;
      }
    }
    return differing;
  }

  /**
   * Adds the two extra lights: blue on the white light's position
   * (50, 90) and magenta on the green light's position (90, 50).
   */
  private void addExtraLights() {
    LightSource.lights.add(new Light(50.0, 90.0, 100, 0x0000FF));
    LightSource.lights.add(new Light(90.0, 50.0, 100, 0xFF00FF));
  }

  @Test
  public void extraLightsContributeWhenOnAndVanishWhenOff() {
    final BVH bvh = mixedScene();
    RendererDelegator.raytracer_all_lights = true;
    final int[] four_lights = render(bvh);
    addExtraLights();
    final int[] six_lights_on = render(bvh);
    assertTrue(countDifferent(four_lights, six_lights_on) > 0,
        "the 5th and 6th lights must change the picture when on");
    RendererDelegator.raytracer_all_lights = false;
    final int[] six_lights_off = render(bvh);
    assertArrayEquals(four_lights, six_lights_off,
        "with the setting off, six installed lights must render exactly "
            + "like the first four alone");
  }

  @Test
  public void extraLightsContributeInSimpleLightingToo() {
    RendererDelegator.simple_lighting = true;
    final BVH bvh = mixedScene();
    // Dim the pinned lights first: at 100% the per-channel scales
    // already saturate at 255 in simple mode (ambient 96 + two
    // lights' worth of 159), so an extra light could add nothing
    // visible. At 10% the scales sit well below saturation and the
    // extra lights at 100% must show.
    for (final Light light : LightSource.lights) {
      light.intensity_pct = 10;
    }
    RendererDelegator.raytracer_all_lights = true;
    final int[] four_lights = render(bvh);
    addExtraLights();
    final int[] six_lights_on = render(bvh);
    assertTrue(countDifferent(four_lights, six_lights_on) > 0,
        "the 5th and 6th lights must change the fast render when on");
    RendererDelegator.raytracer_all_lights = false;
    final int[] six_lights_off = render(bvh);
    assertArrayEquals(four_lights, six_lights_off,
        "with the setting off, the fast render must ignore lights 5 and 6");
  }
}
