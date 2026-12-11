// This code has been placed into the public domain by its author.

/**
 * Springie Olympics: the demo athletes and their judges, plus the
 * headless runner the judges use. Provides the DemoProvider service
 * the command module discovers via ServiceLoader.
 */
module com.springie.olympics.athletes {
  requires com.springie.base;
  requires com.springie.command;
  requires com.springie.edit;
  requires com.springie.engine;
  requires com.springie.gui;
  requires com.springie.io;
  requires com.springie.renderer;
  requires java.desktop;

  provides com.springie.messages.DemoProvider
      with com.springie.demos.DemoCatalog;

  exports com.springie.demos;
}
