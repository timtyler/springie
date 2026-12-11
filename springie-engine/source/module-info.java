// This code has been placed into the public domain by its author.

/**
 * Springie engine: the simulation core — elements (nodes, links,
 * faces), muscles, world state and the ServiceLoader entry points
 * through which models and presets are discovered.
 *
 * <p>Only the packages other modules genuinely use are exported;
 * com.springie.composite.pair and com.springie.elements.nodegrid are
 * used inside this module only and stay encapsulated.
 *
 * <p>Model loading and presets are discovered via ServiceLoader
 * (World.ModelLoader, World.PresetProvider), so this module declares
 * uses for both; the providers live in springie-io and
 * springie-presets.
 */
module com.springie.engine {
  requires com.springie.base;
  requires java.desktop;
  requires java.xml;
  requires org.slf4j;

  uses com.springie.world.World.ModelLoader;
  uses com.springie.world.World.PresetProvider;

  exports com.springie.composite;
  exports com.springie.context;
  exports com.springie.elements;
  exports com.springie.elements.base;
  exports com.springie.elements.clazz;
  exports com.springie.elements.electrostatics;
  exports com.springie.elements.faces;
  exports com.springie.elements.links;
  exports com.springie.elements.lists;
  exports com.springie.elements.nodes;
  exports com.springie.elements.selection;
  exports com.springie.metrics;
  exports com.springie.muscles;
  exports com.springie.scene;
  exports com.springie.world;
}
