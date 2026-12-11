// This code has been placed into the public domain by its author.

/**
 * Springie renderer: the polygon, modern tiled and ray-traced
 * renderers, plus the explosion fragments and particles they draw.
 *
 * <p>Every package here is used by another module (the GUI, the IO
 * readers, or the system integration tests), so all of them are
 * exported.
 */
module com.springie.renderer {
  requires com.springie.base;
  requires com.springie.engine;
  requires java.desktop;

  exports com.springie.explosions.fragments;
  exports com.springie.explosions.particles;
  exports com.springie.render;
  exports com.springie.render.modules;
  exports com.springie.render.modules.modern;
  exports com.springie.render.modules.original;
  exports com.springie.render.modules.raytraced;
  exports com.springie.render.scene;
}
