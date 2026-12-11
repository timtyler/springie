// This code has been placed into the public domain by its author.

/**
 * Springie GUI: the application window, panels, gestures and the
 * widget library and preferences panels that were merged in with
 * it. FrEnd discovers the preferences panels via ServiceLoader,
 * and this module both uses and provides that service.
 *
 * <p>Exported are the packages the demos, the tests and the system
 * integration tests use; the colour picker and the frames are used
 * inside this module only and stay encapsulated.
 */
module com.springie.gui {
  requires com.springie.base;
  requires com.springie.command;
  requires com.springie.core;
  requires com.springie.edit;
  requires com.springie.engine;
  requires com.springie.io;
  requires com.springie.presets;
  requires com.springie.renderer;
  requires java.desktop;
  requires java.xml;
  requires org.slf4j;

  uses com.springie.FrEnd.PreferencesProvider;

  provides com.springie.FrEnd.PreferencesProvider
      with com.springie.gui.panels.preferences.PreferencesPanelsProvider;

  exports com.springie;
  exports com.springie.gui;
  exports com.springie.gui.components;
  exports com.springie.gui.gestures;
  exports com.springie.gui.panels;
  exports com.springie.gui.panels.controls;
  exports com.springie.gui.panels.preferences;
  exports com.springie.gui.state;
}
