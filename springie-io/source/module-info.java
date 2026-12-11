// This code has been placed into the public domain by its author.

/**
 * Springie IO: model file readers and writers, and the resource
 * loader. Provides the ModelLoader service the engine discovers
 * via ServiceLoader.
 *
 * <p>Exported are the packages other modules use directly: the IO
 * entry points, the input API, the SPR reader the presets and edit
 * code use, and the writers the GUI's export menu uses. The
 * individual format readers are reached only through DataInput and
 * stay encapsulated.
 */
module com.springie.io {
  requires com.springie.base;
  requires com.springie.engine;
  requires com.springie.renderer;
  requires java.desktop;
  requires java.xml;
  requires org.slf4j;

  provides com.springie.world.World.ModelLoader
      with com.springie.io.DataInputModelLoader;

  exports com.springie.io;
  exports com.springie.io.in;
  exports com.springie.io.in.readers.spr;
  exports com.springie.io.out;
  exports com.springie.io.out.writers.eig;
  exports com.springie.io.out.writers.fdl;
  exports com.springie.io.out.writers.off;
  exports com.springie.io.out.writers.pov;
  exports com.springie.io.out.writers.spr;
  exports com.springie.io.out.writers.wrl;
}
