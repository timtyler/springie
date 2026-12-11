// This code has been placed into the public domain by its author.

/**
 * Springie edit: the model modification operations (create, delete,
 * resize, stellate, colour, ...).
 *
 * <p>Only the modification packages other modules genuinely use are
 * exported; flags, resize and segmentation are used inside this
 * module only and stay encapsulated.
 */
module com.springie.edit {
  requires com.springie.base;
  requires com.springie.engine;
  requires com.springie.io;
  requires com.springie.renderer;
  requires java.desktop;
  requires org.slf4j;

  exports com.springie.modification;
  exports com.springie.modification.colour;
  exports com.springie.modification.delete;
  exports com.springie.modification.faces;
  exports com.springie.modification.geodesic;
  exports com.springie.modification.hexagons;
  exports com.springie.modification.links;
  exports com.springie.modification.polyhedra;
  exports com.springie.modification.pre;
  exports com.springie.modification.projection;
  exports com.springie.modification.stellation;
  exports com.springie.modification.velocity;
}
