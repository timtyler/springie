package com.springie.render.modules.modern;

import com.springie.elements.DeepObjectColourCalculator;
import com.springie.elements.clazz.Clazz;
import com.springie.elements.nodes.Node;
import com.springie.elements.nodes.NodeTypeFactory;
import com.springie.geometry.Coords;
import com.springie.geometry.Point3D;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The "Node polyhedron" dropdown offers C60, Dodecahedron, Octahedron,
 * Cube, Icosahedron, Square, Hexagon, Octagon and Circle. Square,
 * Hexagon, Octagon and Circle are flat shapes in the z = 0 plane, so
 * they only render if their winding survives the backface test in
 * ElementRendererNode.isVisible. These tests pin that
 * every offered polyhedron actually produces polygons.
 */
class ElementRendererNodeTest {

  private boolean saved_depth_is_relative;
  private int saved_x_pixelso2;
  private int saved_y_pixelso2;
  private int saved_shift_constant_x;
  private int saved_shift_constant_y;
  private int saved_shift_constant_z;

  @BeforeEach
  void isolateStatics() {
    // getColourOfDeepObject would otherwise go through ContextManager and
    // need a booted app; with the absolute path the depth factor is exactly
    // 1024, so colours pass through unchanged.
    this.saved_depth_is_relative = DeepObjectColourCalculator.depth_is_relative;
    DeepObjectColourCalculator.depth_is_relative = false;
    // Pin the projection so screen radii/offsets below are exact,
    // whatever earlier tests in this JVM left behind.
    this.saved_x_pixelso2 = Coords.x_pixelso2;
    this.saved_y_pixelso2 = Coords.y_pixelso2;
    this.saved_shift_constant_x = Coords.shift_constant_x;
    this.saved_shift_constant_y = Coords.shift_constant_y;
    this.saved_shift_constant_z = Coords.shift_constant_z;
    Coords.x_pixelso2 = 400;
    Coords.y_pixelso2 = 300;
    Coords.shift_constant_x = 0;
    Coords.shift_constant_y = 0;
    Coords.shift_constant_z = Coords.shift_shifted;
  }

  @AfterEach
  void restoreStatics() {
    DeepObjectColourCalculator.depth_is_relative = this.saved_depth_is_relative;
    Coords.x_pixelso2 = this.saved_x_pixelso2;
    Coords.y_pixelso2 = this.saved_y_pixelso2;
    Coords.shift_constant_x = this.saved_shift_constant_x;
    Coords.shift_constant_y = this.saved_shift_constant_y;
    Coords.shift_constant_z = this.saved_shift_constant_z;
  }

  private static Node testNode() {
    final Node node = new Node(new Point3D(0, 0, 1 << 20), 42,
        new NodeTypeFactory());
    node.type.setSize(1 << 16);
    node.clazz = new Clazz(0xFFFF0000);
    return node;
  }

  private static void assertRenders(final String name, final ObjectBase shape) {
    final PolygonComposite composite = ElementRendererNode.get(shape,
        testNode());
    assertTrue(composite.array.length > 0,
        name + " must survive the backface test and render polygons");
  }

  @Test
  void squareSurvivesTheBackfaceTest() {
    assertRenders("Square", new SimpleSquare());
  }

  @Test
  void hexagonSurvivesTheBackfaceTest() {
    assertRenders("Hexagon", new SimpleHexagon());
  }

  @Test
  void octagonSurvivesTheBackfaceTest() {
    assertRenders("Octagon", new SimpleOctagon());
  }

  @Test
  void circleSurvivesTheBackfaceTest() {
    assertRenders("Circle", new SimpleCircle());
  }

  @Test
  void circleHasOneVertexPerSide() {
    final SimpleCircle circle = new SimpleCircle();
    assertTrue(circle.points.length == SimpleCircle.SIDES,
        "Circle must have " + SimpleCircle.SIDES + " vertices, had "
            + circle.points.length);
    assertTrue(circle.faces.length == 1
        && circle.faces[0].length == SimpleCircle.SIDES,
        "Circle must be one face with " + SimpleCircle.SIDES + " corners");
  }

  @Test
  void circleRendersAtSmallRadiiAndSubPixelOffsets() {
    // Regression test for the Circle flicker (Tim, 2026-12-13): the
    // backface test used only the first three projected points, which
    // for the 32-gon are adjacent vertices near the top of the disc,
    // where the tangent is nearly horizontal. Integer rounding in the
    // projection flipped that tiny cross product's sign as the node
    // moved sub-pixel, culling the whole disc intermittently -- at a
    // ~24px screen radius most offsets were culled, centre included.
    // Fix (Tim): the circle is always visible, no backface test.
    // Sweep screen radii and sub-pixel node offsets: the disc must
    // render at every one. At z = 1 << 20 the projection denominator
    // is 1280, so radius = screen_radius * 1280 and an offset step of
    // 160 is 1/8 pixel.
    final SimpleCircle circle = new SimpleCircle();
    final int[] screen_radii = {2, 3, 5, 8, 12, 16, 20, 24};
    for (final int screen_radius : screen_radii) {
      for (int dx = -1280; dx <= 1280; dx += 160) {
        for (int dy = -1280; dy <= 1280; dy += 160) {
          final Node node = new Node(new Point3D((400 << 8) + dx,
              (300 << 8) + dy, 1 << 20), 42, new NodeTypeFactory());
          node.type.setSize(screen_radius * 1280);
          node.clazz = new Clazz(0xFFFF0000);
          final PolygonComposite composite = ElementRendererNode.get(circle,
              node);
          assertTrue(composite.array.length > 0,
              "Circle must render at screen radius " + screen_radius
                  + "px, offset (" + dx + "," + dy + ")");
        }
      }
    }
  }

  @Test
  void c60SurvivesTheBackfaceTest() {
    assertRenders("C60", new SimpleC60());
  }

  @Test
  void c60HasFootballTopology() {
    final SimpleC60 c60 = new SimpleC60();
    // Truncated icosahedron: 60 vertices, 12 pentagons + 20 hexagons.
    assertTrue(c60.points.length == 60,
        "C60 must have 60 vertices, had " + c60.points.length);
    assertTrue(c60.faces.length == 32,
        "C60 must have 32 faces, had " + c60.faces.length);
    int pentagons = 0;
    int hexagons = 0;
    for (final int[] face : c60.faces) {
      if (face.length == 5) {
        pentagons++;
      } else if (face.length == 6) {
        hexagons++;
      }
    }
    assertTrue(pentagons == 12,
        "C60 must have 12 pentagonal faces, had " + pentagons);
    assertTrue(hexagons == 20,
        "C60 must have 20 hexagonal faces, had " + hexagons);
  }

  @Test
  void everyDropdownPolyhedronRenders() {
    assertRenders("Dodecahedron", new SimpleDodecahedron());
    assertRenders("Octahedron", new SimpleOctahedron());
    assertRenders("Cube", new SimpleCube());
    assertRenders("Icosahedron", new SimpleIcosahedron());
    assertRenders("Square", new SimpleSquare());
    assertRenders("Hexagon", new SimpleHexagon());
    assertRenders("Octagon", new SimpleOctagon());
    assertRenders("Circle", new SimpleCircle());
    assertRenders("C60", new SimpleC60());
  }
}
