package com.springie.render.modules.modern;

import com.springie.elements.DeepObjectColourCalculator;
import com.springie.elements.clazz.Clazz;
import com.springie.elements.nodes.Node;
import com.springie.elements.nodes.NodeTypeFactory;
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

  @BeforeEach
  void isolateStatics() {
    // getColourOfDeepObject would otherwise go through ContextManager and
    // need a booted app; with the absolute path the depth factor is exactly
    // 1024, so colours pass through unchanged.
    this.saved_depth_is_relative = DeepObjectColourCalculator.depth_is_relative;
    DeepObjectColourCalculator.depth_is_relative = false;
  }

  @AfterEach
  void restoreStatics() {
    DeepObjectColourCalculator.depth_is_relative = this.saved_depth_is_relative;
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
