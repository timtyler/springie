// This code has been placed into the public domain by its author.

/**
 * Springie presets: the bundled demo models. Provides the
 * PresetProvider service the engine discovers via ServiceLoader.
 */
module com.springie.presets {
  requires com.springie.base;
  requires com.springie.engine;
  requires com.springie.io;
  requires java.xml;
  requires org.slf4j;

  provides com.springie.world.World.PresetProvider
      with com.springie.presets.PresetObjectsProvider;

  exports com.springie.presets;
}
